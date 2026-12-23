/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.live.LiveResult;
import ru.jimmo.edt.sonarq.core.merge.LiveAnalysis;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.scope.ChangedLineSet;
import ru.jimmo.edt.sonarq.core.scope.LocalChange;
import ru.jimmo.edt.sonarq.core.scope.LocalChange.Kind;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges;
import ru.jimmo.edt.sonarq.core.serverdata.AnalysedText;
import ru.jimmo.edt.sonarq.core.state.FileTicket;
import ru.jimmo.edt.sonarq.core.state.Layer;
import ru.jimmo.edt.sonarq.core.state.ProjectIssues;
import ru.jimmo.edt.sonarq.ui.session.LayerTexts.OldText;
import ru.jimmo.edt.sonarq.ui.session.TrackedModule.LinesBase;

/**
 * The modules of one session that have a local state: the changed ones and those the list does not cover, which are
 * analysed live, and the open ones, whose issues only have to be at the right places. Without a server the open ones
 * are analysed live too.
 *
 * <p>For each of them it gets the current text (of the editor, or the saved one), the texts the server analysed and,
 * when these cannot be read, the changed lines; gives all of that to {@link ProjectIssues}; and tells the engine what
 * to analyse next. The active module comes first, then the other open ones, then those the user saved in an editor,
 * which many files written at once must not displace, then those changed last.
 *
 * <p>Must be used on the lane of the session.
 */
final class ChangedModules
{
    /** How many changed modules are analysed live. */
    static final int LIMIT = 200;

    private static final int PARALLEL_READS = 3;

    /** More modules changed at once are a checkout or a generator, not the user; git tells which of them count. */
    private static final int MAX_PRESUMED = 20;

    private static final String MODULE_SUFFIX = ".bsl"; //$NON-NLS-1$

    private static final List<Layer> NEWEST_FIRST = List.of(Layer.MERGE_REQUEST, Layer.BASELINE);

    private final SessionContext context;

    private final int limit;

    private final Runnable workChanged;

    private final Map<String, TrackedModule> modules = new HashMap<>();

    private final Map<String, OpenText> open = new HashMap<>();

    /** When a module was opened, edited or saved, by a counter. */
    private final Map<String, Long> recent = new HashMap<>();

    private final Map<Layer, OldTexts> layers = new EnumMap<>(Layer.class);

    /** The present texts that came with a list, so that its issues are never at the places of the old ones. */
    private final Map<String, SourceText> arrived = new HashMap<>();

    private long uses;

    /** What git told, {@code null} until it did. */
    private LocalChanges found;

    /** What is taken for changed while git cannot tell. */
    private final SessionEdits edits = new SessionEdits();

    /** Modules saved since, which are taken for changed until git tells. */
    private final Set<String> presumed = new HashSet<>();

    /** The changes with the unsaved modules. */
    private LocalChanges current = new LocalChanges(null, null, Map.of());

    private ChangesState state = ChangesState.CALCULATING;

    /** The module the user works in, or {@code null}. */
    private String active;

    /** Whether modules are analysed live at all. */
    private boolean live;

    /** Whether the open modules are analysed live even if nobody changed them. */
    private boolean openLive;

    /** The folder of the sources with a slash at the end, empty for the project folder. */
    private String sourceFolder = ""; //$NON-NLS-1$

    /** What the server puts before the path of a file. */
    private String componentPrefix = ""; //$NON-NLS-1$

    /** Identifies the engine the results come from, {@code null} until there is one. */
    private String engine;

    private int reads;

    private final Set<Background.Cancellation> runningReads = new HashSet<>();

    private boolean started;

    /**
     * @param context the session, not {@code null}
     * @param limit how many modules are analysed live
     * @param workChanged called when there may be something new for the engine, or its present work became useless, not
     *     {@code null}
     */
    ChangedModules(SessionContext context, int limit, Runnable workChanged)
    {
        this.context = context;
        this.limit = limit;
        this.workChanged = workChanged;
    }

    ChangesState state()
    {
        return state;
    }

    /**
     * Starts from the beginning for another binding. The store has dropped its files already. The open editors are
     * remembered, the lists of the server are not.
     *
     * @param newSourceFolder the folder of the sources with a slash at the end, or empty, not {@code null}
     * @param newComponentPrefix what the server puts before the path of a file, not {@code null}
     */
    void reset(String newSourceFolder, String newComponentPrefix)
    {
        started = true;
        // They would go on asking the server of the old binding.
        layers.clear();
        sourceFolder = newSourceFolder;
        componentPrefix = newComponentPrefix;
        edits.askAgain();
        clear();
    }

    /** Starts from the beginning after a checkout. The store has dropped its files already, but not its lists. */
    void restart()
    {
        edits.checkoutChanged();
        clear();
    }

    private void clear()
    {
        cancelReads();
        modules.clear();
        presumed.clear();
        found = null;
        update();
    }

    /**
     * To be called before {@link #reset}.
     *
     * @param newOpenLive whether open modules are analysed live even if nobody changed them, because no server has
     *     looked at them
     */
    void setOpenLive(boolean newOpenLive)
    {
        openLive = newOpenLive;
    }

    /** Stops the reading. */
    void cancelReads()
    {
        runningReads.forEach(Background.Cancellation::cancel);
        runningReads.clear();
    }

    /**
     * @param newLive whether modules are analysed live
     */
    void setLive(boolean newLive)
    {
        if (live != newLive)
        {
            live = newLive;
            update();
        }
    }

    /**
     * @param changes what git told, not {@code null}
     * @param savedMeanwhile the files saved while it was asked, which it may have missed, not {@code null}
     */
    void setChanges(LocalChanges changes, Set<String> savedMeanwhile)
    {
        found = inScope(changes);
        edits.gitTold(found, savedMeanwhile);
        if (changes.isKnown())
        {
            presumed.retainAll(savedMeanwhile);
        }
        presume(savedMeanwhile);
        modules.values().stream().filter(module -> module.unreadable).forEach(TrackedModule::wantText);
        update();
    }

    /** Makes a file that was moved out of the modules a deleted one, and a file moved into them an added one. */
    private LocalChanges inScope(LocalChanges changes)
    {
        Map<String, LocalChange> files = new HashMap<>(changes.files());
        for (LocalChange change : changes.files().values())
        {
            if (change.kind() == Kind.RENAMED && isModule(change.path()) != isModule(change.oldPath()))
            {
                files.put(change.path(), new LocalChange(change.path(), Kind.ADDED, null));
                files.putIfAbsent(change.oldPath(),
                    new LocalChange(change.oldPath(), Kind.DELETED, change.oldPath()));
            }
        }
        return new LocalChanges(changes.problem(), changes.mergeBase(), files);
    }

    /**
     * Takes the texts behind the lists. When some of the modules are {@linkplain OldTexts#outdated() outdated}, it must
     * be called before the store gets the list.
     *
     * @param newLayers the lists in use, not {@code null}
     */
    void setLayers(Map<Layer, OldTexts> newLayers)
    {
        layers.clear();
        layers.putAll(newLayers);
        for (TrackedModule module : modules.values())
        {
            for (Layer layer : Layer.values())
            {
                if (!layers.containsKey(layer))
                {
                    module.forgetOld(layer);
                }
            }
        }
        layers.forEach((layer, texts) ->
        {
            texts.outdated().forEach((path, known) ->
            {
                putOld(modules.computeIfAbsent(path, TrackedModule::new), layer, texts, known.old());
                arrived.put(path, known.present());
            });
            texts.ready().forEach((path, old) ->
            {
                if (modules.containsKey(path))
                {
                    putOld(modules.get(path), layer, texts, old);
                }
            });
        });
        update();
        arrived.clear();
    }

    private void putOld(TrackedModule module, Layer layer, OldTexts texts, SourceText old)
    {
        module.put(layer,
            new TrackedModule.Old(texts, new OldText(module.path, AnalysedText.State.PRESENT, old)));
        acceptOld(module, layer);
    }

    /**
     * @return the paths of the modules open in editors, never {@code null}
     */
    Set<String> openPaths()
    {
        return Set.copyOf(open.keySet());
    }

    /**
     * Records the text of an open editor: when it is opened, edited, saved or its changes are dropped.
     *
     * @param path the project-relative path, not {@code null}
     * @param text the text, not {@code null}
     * @param unsaved whether it differs from the saved one
     */
    void editorChanged(String path, SourceText text, boolean unsaved)
    {
        OpenText before = open.get(path);
        SourceText saved = !unsaved ? text : before != null ? before.saved() : null;
        boolean wasSaved = !unsaved && before != null && before.unsaved();
        if (wasSaved && (before.saved() == null || !before.saved().sameLines(text)))
        {
            edits.saved(path);
        }
        open.put(path, new OpenText(text, unsaved, saved));
        touch(path);
        update();
    }

    /**
     * @param path the project-relative path, not {@code null}
     */
    void editorClosed(String path)
    {
        if (open.remove(path) == null)
        {
            return;
        }
        // Unsaved changes may have been dropped.
        wantText(path);
        update();
    }

    /**
     * @param path the project-relative path of the module the user works in, or {@code null}
     */
    void setActive(String path)
    {
        active = path;
        if (path != null)
        {
            touch(path);
        }
        update();
    }

    /**
     * Records that files were written, created, moved or deleted on the disk. Only the modules among them count.
     *
     * @param files the files, not {@code null}
     */
    void saved(FileChanges files)
    {
        FileChanges changes = files.only(this::isModule);
        edits.changedOnDisk(changes);
        Set<String> paths = changes.paths();
        for (String path : paths)
        {
            wantText(path);
            touch(path);
        }
        if (found != null)
        {
            presume(paths);
        }
        update();
    }

    private void presume(Collection<String> paths)
    {
        if (paths.size() <= MAX_PRESUMED)
        {
            paths.stream().filter(this::isModule).forEach(presumed::add);
        }
    }

    /**
     * Forgets the results of another engine.
     *
     * @param newEngine identifies the engine with its rules and metadata, not {@code null}
     */
    void engineChanged(String newEngine)
    {
        engine = newEngine;
        modules.values().forEach(TrackedModule::forgetResults);
    }

    /**
     * @return whether there is something to analyse now
     */
    boolean hasWork()
    {
        return nextTask() != null;
    }

    /**
     * @return whether any module that is analysed live has a result, perhaps of an older text
     */
    boolean hasResults()
    {
        return modules.values().stream().anyMatch(module -> module.live && module.result != null);
    }

    /** Records that no results will come for now. The next engine tries everything again. */
    void engineFailed()
    {
        for (TrackedModule module : modules.values())
        {
            if (module.live && module.needsResult())
            {
                ticket(module).ifPresent(context.issues()::failLive);
            }
            module.forgetFailures();
        }
    }

    /**
     * @return the most important text to analyse now, or {@code null} when there is none
     */
    LiveTask nextTask()
    {
        for (TrackedModule module : ordered())
        {
            LiveTask task = module.live && isRead(module) ? taskOf(module) : null;
            if (task != null)
            {
                return task;
            }
        }
        return null;
    }

    /**
     * @param task a task given out earlier, not {@code null}
     * @return whether its result is still of use
     */
    boolean isNeeded(LiveTask task)
    {
        TrackedModule module = modules.get(task.path());
        if (module == null || !module.live || module.deleted)
        {
            return false;
        }
        if (task.current())
        {
            return module.needsResult() && module.text.sameLines(task.text());
        }
        for (TrackedModule.Old old : module.olds())
        {
            if (old.needsAnalysis() && old.hasText(task.text()))
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Takes the outcome of a task.
     *
     * @param task the task, not {@code null}
     * @param result the outcome, not {@code null}
     */
    void accept(LiveTask task, LiveResult result)
    {
        if (!isNeeded(task))
        {
            return;
        }
        TrackedModule module = modules.get(task.path());
        LiveAnalysis analysis = null;
        switch (result.status())
        {
            case COMPLETE -> analysis =
                LiveResults.toAnalysis(result, task.text(), engine, componentPrefix + module.path);
            // Repeating it would give the same; another text or engine may do better.
            case PARSE_ERROR, REJECTED, ENGINE_FAILED -> analysis = null;
            case SUPERSEDED, ENGINE_STOPPED ->
            {
                return;
            }
        }
        if (task.current())
        {
            acceptCurrent(module, analysis);
        }
        // The same text may be the current one and that of both lists.
        for (Layer layer : NEWEST_FIRST)
        {
            TrackedModule.Old old = module.old(layer);
            if (old != null && old.needsAnalysis() && old.hasText(task.text()))
            {
                old.analysis = analysis;
                old.failed = analysis == null;
                acceptOld(module, layer);
            }
        }
        if (!task.current() && module.needsResult() && module.text.sameLines(task.text()))
        {
            acceptCurrent(module, analysis);
        }
    }

    private void acceptCurrent(TrackedModule module, LiveAnalysis analysis)
    {
        FileTicket ticket = ticket(module).orElseThrow();
        if (analysis != null)
        {
            module.result = analysis;
            context.issues().acceptLive(ticket, analysis);
        }
        else
        {
            module.failed = true;
            context.issues().failLive(ticket);
        }
    }

    private void acceptOld(TrackedModule module, Layer layer)
    {
        ticket(module).ifPresent(ticket -> context.issues().acceptAnalysed(ticket, layer,
            module.old(layer).toAnalysed(module.live)));
    }

    private Optional<FileTicket> ticket(TrackedModule module)
    {
        return context.issues().ticketOf(module.path);
    }

    private static LiveTask task(TrackedModule module, String modulePath, SourceText text, boolean current)
    {
        return new LiveTask(module.path, modulePath, text, current);
    }

    private LiveTask taskOf(TrackedModule module)
    {
        String modulePath = module.path.substring(sourceFolder.length());
        for (Layer layer : NEWEST_FIRST)
        {
            TrackedModule.Old old = module.old(layer);
            if (old != null && old.needsAnalysis())
            {
                return task(module, modulePath, old.text.text(), false);
            }
            if (layer == Layer.MERGE_REQUEST && old != null && module.needsResult())
            {
                // The older list matters less than the text the user sees.
                return task(module, modulePath, module.text, true);
            }
        }
        return module.needsResult() ? task(module, modulePath, module.text, true) : null;
    }

    private void touch(String path)
    {
        recent.put(path, ++uses);
    }

    private void wantText(String path)
    {
        TrackedModule module = modules.get(path);
        if (module != null)
        {
            module.wantText();
        }
    }

    private boolean isModule(String path)
    {
        return path.startsWith(sourceFolder) && path.toLowerCase(Locale.ROOT).endsWith(MODULE_SUFFIX);
    }

    private Comparator<String> byImportance()
    {
        return Comparator.comparing((String path) -> !path.equals(active))
            .thenComparing(path -> !open.containsKey(path))
            .thenComparing(path -> !edits.isSavedInEditor(path))
            .thenComparing(path -> -recent.getOrDefault(path, 0L))
            .thenComparing(Comparator.naturalOrder());
    }

    private List<TrackedModule> ordered()
    {
        return modules.keySet().stream().sorted(byImportance()).map(modules::get).toList();
    }

    /** Brings everything in line with the changes, the editors and the settings. */
    private void update()
    {
        if (!started)
        {
            return;
        }
        Map<String, LocalChange> changes = changes();
        Stream<String> changed = changes.values().stream().filter(change -> !isDeleted(change)).map(LocalChange::path);
        Set<String> outdated = layers.values().stream().flatMap(texts -> texts.outdated().keySet().stream())
            .collect(Collectors.toSet());
        Stream<String> uncovered = Stream
            .concat(outdated.stream(), layers.values().stream().flatMap(texts -> texts.uncovered().stream()))
            .filter(path -> !changes.containsKey(path));
        List<String> candidates = Stream.concat(changed, uncovered).filter(this::isModule).distinct()
            .sorted(byImportance()).toList();
        Set<String> analysed = new HashSet<>(candidates.subList(0, Math.min(limit, candidates.size())));
        int analysedCandidates = analysed.size();
        if (openLive)
        {
            open.keySet().stream().filter(this::isModule).forEach(analysed::add);
        }
        Set<String> wanted = new HashSet<>(analysed);
        // Their issues have to be moved even if they are not analysed.
        wanted.addAll(outdated);
        open.keySet().stream().filter(this::isModule).forEach(wanted::add);
        changes.values().stream().filter(change -> isModule(change.path()) && isDeleted(change))
            .forEach(change -> wanted.add(change.path()));
        for (String path : List.copyOf(modules.keySet()))
        {
            if (!wanted.contains(path))
            {
                modules.remove(path);
                context.issues().closeFile(path);
            }
        }
        for (String path : wanted)
        {
            track(modules.computeIfAbsent(path, TrackedModule::new), changes.get(path),
                live && analysed.contains(path));
        }
        recent.keySet().removeIf(path -> !wanted.contains(path) && !changes.containsKey(path));
        boolean known = found != null && found.isKnown();
        current = known ? new LocalChanges(null, found.mergeBase(), changes)
            : found != null ? found : new LocalChanges(null, null, Map.of());
        Set<String> edited = known || found == null ? Set.of()
            : changes.keySet().stream().filter(this::isModule).collect(Collectors.toSet());
        Map<Boolean, Set<String>> chosen = candidates.stream().filter(changes::containsKey)
            .collect(Collectors.partitioningBy(path -> analysed.contains(path) && !modules.get(path).unreadable,
                Collectors.toSet()));
        state = new ChangesState(found != null, found != null ? found.problem() : null,
            known ? current.toChangeScope() : ChangesState.CALCULATING.scope(), edited, candidates.size(),
            analysedCandidates, chosen.get(true), chosen.get(false));
        startReads();
        context.stateChanged().run();
        workChanged.run();
    }

    private boolean isDeleted(LocalChange change)
    {
        return change.kind() == Kind.DELETED && !open.containsKey(change.path());
    }

    private Map<String, LocalChange> changes()
    {
        Map<String, LocalChange> changes = new TreeMap<>(found != null ? found.files() : Map.of());
        if (found != null && !found.isKnown())
        {
            changes.putAll(edits.all());
        }
        else
        {
            presumed.forEach(path -> addPresumed(changes, path));
        }
        open.forEach((path, editor) ->
        {
            if (editor.unsaved())
            {
                changes.putIfAbsent(path, new LocalChange(path, Kind.MODIFIED, path));
            }
        });
        return changes;
    }

    /** Adds a file saved since git was asked. What git told of it stays, unless the file is gone or back since. */
    private void addPresumed(Map<String, LocalChange> changes, String path)
    {
        LocalChange told = changes.get(path);
        LocalChange change = edits.undecided(path);
        if (change == null)
        {
            // Moved away.
            changes.remove(path);
        }
        else if (told == null || (told.kind() == Kind.DELETED) != (change.kind() == Kind.DELETED))
        {
            changes.put(path, change);
        }
    }

    private void track(TrackedModule module, LocalChange change, boolean newLive)
    {
        ProjectIssues issues = context.issues();
        if (!oldPath(module.change, module.path).equals(oldPath(change, module.path)))
        {
            module.forgetOld();
        }
        module.change = change;
        if (change != null && isDeleted(change))
        {
            if (!module.deleted)
            {
                module.deleted = true;
                module.live = false;
                module.setText(null);
                module.result = null;
                module.forgetOld();
                issues.fileDeleted(module.path);
            }
            skipOldTexts(module);
            return;
        }
        if (module.deleted)
        {
            module.deleted = false;
            module.forgetOld();
        }
        boolean liveChanged = module.live != newLive;
        module.live = newLive;
        if (liveChanged)
        {
            module.result = null;
            module.failed = false;
        }
        OpenText editor = open.get(module.path);
        module.textWanted = editor == null
            && (module.textWanted || module.text == null && !module.reading && !module.unreadable);
        SourceText newText = editor != null ? editor.text() : module.text == null ? arrived.get(module.path) : null;
        boolean edited = newText != null && (module.text == null || !module.text.sameLines(newText));
        if (edited)
        {
            module.setText(newText);
        }
        if (edited || liveChanged && module.text != null)
        {
            publishText(module, liveChanged);
        }
    }

    /**
     * Gives the current text to the store.
     *
     * @param module the module with a text
     * @param withOldTexts whether the store has to be told the analysed texts again
     */
    private void publishText(TrackedModule module, boolean withOldTexts)
    {
        boolean added = ticket(module).isEmpty();
        FileTicket ticket = context.issues().textChanged(module.path, module.text, module.lines);
        if (!module.live)
        {
            context.issues().skipLive(ticket);
        }
        else if (module.hasResult())
        {
            // An undone edit leads back to a text that was analysed already.
            context.issues().acceptLive(ticket, module.result);
        }
        else if (module.failed)
        {
            context.issues().failLive(ticket);
        }
        if (added || withOldTexts)
        {
            for (Layer layer : NEWEST_FIRST)
            {
                if (module.old(layer) != null)
                {
                    acceptOld(module, layer);
                }
            }
        }
    }

    private static String oldPath(LocalChange change, String path)
    {
        return change != null && change.kind() == Kind.RENAMED ? change.oldPath() : path;
    }

    /** Nothing is compared for a deleted file, so its analysed text is not read. */
    private void skipOldTexts(TrackedModule module)
    {
        layers.forEach((layer, texts) ->
        {
            TrackedModule.Old old = module.old(layer);
            if (old == null || old.source != texts)
            {
                module.put(layer,
                    new TrackedModule.Old(texts, new OldText(module.path, AnalysedText.State.UNAVAILABLE, null)));
                acceptOld(module, layer);
            }
        });
    }

    /** Tells whether everything that comes from the disk, git and the server is there. */
    private boolean isRead(TrackedModule module)
    {
        return !module.deleted && !module.reading && nextRead(module) == null;
    }

    private void startReads()
    {
        if (reads >= PARALLEL_READS)
        {
            return;
        }
        for (TrackedModule module : ordered())
        {
            Read read = module.deleted || module.reading ? null : nextRead(module);
            if (read != null)
            {
                start(module, read);
                if (reads >= PARALLEL_READS)
                {
                    return;
                }
            }
        }
    }

    /** Finds what is missing for a module, {@code null} when nothing is. */
    private Read nextRead(TrackedModule module)
    {
        String path = module.path;
        if (module.textWanted)
        {
            int saves = module.saves;
            return new Read(monitor ->
            {
                SourceText text = context.host().read(path).map(SourceText::of).orElse(null);
                return () -> textRead(module, saves, text);
            }, () -> textRead(module, saves, null));
        }
        for (Layer layer : NEWEST_FIRST)
        {
            OldTexts texts = layers.get(layer);
            if (texts != null && (module.old(layer) == null || module.old(layer).source != texts))
            {
                LocalChange change = module.change;
                return new Read(monitor ->
                {
                    OldText old = texts.read(path, change, monitor);
                    return () -> oldTextRead(module, layer, texts, change, old);
                }, () -> oldTextRead(module, layer, texts, change,
                    new OldText(path, AnalysedText.State.UNAVAILABLE, null)));
            }
        }
        LinesBase base = linesBase(module);
        if (module.live && !base.equals(module.linesBase) && module.text != null && found != null
            && module.lacksOldText())
        {
            Path folder = context.host().folder();
            LocalChanges changes = current;
            SourceText text = module.text;
            return new Read(monitor ->
            {
                Set<Integer> lines = ChangedLineSet.of(folder, changes, path, text).orElse(null);
                return () -> linesRead(module, text, base, lines);
            }, () -> linesRead(module, text, base, null));
        }
        return null;
    }

    private LinesBase linesBase(TrackedModule module)
    {
        LocalChange change = current.files().get(module.path);
        return new LinesBase(current.mergeBase(), change != null ? change.oldPath() : module.path);
    }

    private void start(TrackedModule module, Read read)
    {
        reads++;
        module.reading = true;
        // It is wanted again when the file is saved during the reading.
        module.textWanted = false;
        Background.Cancellation cancellation = new Background.Cancellation();
        runningReads.add(cancellation);
        context.background().run(cancellation, read.work(), (applied, failure) ->
        {
            reads--;
            runningReads.remove(cancellation);
            module.reading = false;
            if (modules.get(module.path) == module && !module.deleted)
            {
                if (applied != null)
                {
                    applied.run();
                }
                else if (!cancellation.isCanceled())
                {
                    Platform.getLog(ChangedModules.class).warn(failure.getMessage(), failure);
                    read.fallback().run();
                }
            }
            startReads();
            workChanged.run();
        });
    }

    private void textRead(TrackedModule module, int saves, SourceText text)
    {
        if (module.saves != saves)
        {
            // Saved again meanwhile; the new text is wanted already.
            return;
        }
        if (open.containsKey(module.path))
        {
            // The editor knows better.
            return;
        }
        boolean wasUnreadable = module.unreadable;
        if (text == null)
        {
            // It waits for the next change or answer of git. What is known belongs to another text.
            module.loseText();
            context.issues().closeFile(module.path);
        }
        else if (module.text == null || !module.text.sameLines(text))
        {
            module.setText(text);
            publishText(module, false);
        }
        if (module.unreadable != wasUnreadable)
        {
            update();
        }
    }

    /** Takes an analysed text, unless it was looked for in another list or at another path than it would be now. */
    private void oldTextRead(TrackedModule module, Layer layer, OldTexts texts, LocalChange change, OldText text)
    {
        if (layers.get(layer) != texts
            || !oldPath(change, module.path).equals(oldPath(module.change, module.path)))
        {
            return;
        }
        TrackedModule.Old old = new TrackedModule.Old(texts, text);
        if (text.text() != null)
        {
            // A new analysis or the other list often has the same text.
            for (Layer known : Layer.values())
            {
                TrackedModule.Old other = module.old(known);
                if (other != null && other.hasText(text.text()) && !other.needsAnalysis())
                {
                    old.analysis = other.analysis;
                    old.failed = other.failed;
                }
            }
        }
        module.put(layer, old);
        acceptOld(module, layer);
    }

    /** Takes the changed lines, unless the text or what it is compared with is another one now. */
    private void linesRead(TrackedModule module, SourceText text, LinesBase base, Set<Integer> lines)
    {
        if (module.text != text || !base.equals(linesBase(module)))
        {
            return;
        }
        boolean changed = !Objects.equals(module.lines, lines);
        module.linesBase = base;
        module.lines = lines;
        if (changed)
        {
            publishText(module, false);
        }
    }

    /**
     * The text of an editor.
     *
     * @param text the text
     * @param unsaved whether it differs from the saved one
     * @param saved the saved one, {@code null} when it is not known
     */
    private record OpenText(SourceText text, boolean unsaved, SourceText saved)
    {
    }

    /**
     * Something to read for a module.
     *
     * @param work reads it in the background and returns what to do with it on the lane
     * @param fallback goes on without it after a failure, instead of trying for ever
     */
    private record Read(Background.Work<Runnable> work, Runnable fallback)
    {
    }
}
