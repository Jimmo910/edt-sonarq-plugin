/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Predicate;

import ru.jimmo.edt.sonarq.core.merge.AnalysedFile;
import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.FileMergeInput;
import ru.jimmo.edt.sonarq.core.merge.FileMerger;
import ru.jimmo.edt.sonarq.core.merge.ListedIssues;
import ru.jimmo.edt.sonarq.core.merge.LiveAnalysis;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.ServerLayer;
import ru.jimmo.edt.sonarq.core.merge.SourceText;

/**
 * The only owner of the issues of one workspace project.
 *
 * <p>Holds three layers: the issues of the analysed branch, those of the merge request and the live results of
 * locally changed files. Every request takes a ticket when it starts; a result whose ticket no longer matches
 * the state is dropped. {@link #merged()} is the reconciled state of all layers.
 *
 * <p>All methods may be called from any thread and return quickly. Files are merged on the executor, one run at
 * a time and only those touched since the last run, and listeners are called there without any lock held. So
 * {@link #merged()} follows a change with a delay, unless the executor runs tasks in place.
 */
public final class ProjectIssues
{
    private final Executor executor;

    private final List<ProjectIssuesListener> listeners = new CopyOnWriteArrayList<>();

    /** Guards every mutable field below. */
    private final Object lock = new Object();

    private final Map<Layer, LayerData> layers = new EnumMap<>(Layer.class);

    private final Map<Layer, Long> refreshes = new EnumMap<>(Layer.class);

    private final Map<String, WorkingFile> files = new HashMap<>();

    /** The files to merge again. */
    private final Set<String> dirty = new HashSet<>();

    /** Whether the status of a layer or the issues without a file changed. */
    private boolean layersDirty;

    private boolean publishing;

    private IssueMapping mapping;

    private long binding;

    private long checkout;

    private long engine;

    private long lastLifetime;

    /** The binding {@link #merged} belongs to. */
    private long mergedBinding;

    /** Written under the lock by the one publishing run, read by anyone. */
    private volatile ProjectIssuesSnapshot merged = ProjectIssuesSnapshot.EMPTY;

    /**
     * @param executor runs merging and listeners; must not be the UI thread, not {@code null}
     */
    public ProjectIssues(Executor executor)
    {
        this.executor = Objects.requireNonNull(executor);
        for (Layer layer : Layer.values())
        {
            refreshes.put(layer, 0L);
        }
    }

    /**
     * @return the last published snapshot, never {@code null}
     */
    public ProjectIssuesSnapshot merged()
    {
        return merged;
    }

    /**
     * @param listener gets the snapshots published from now on, not {@code null}
     */
    public void addListener(ProjectIssuesListener listener)
    {
        listeners.add(listener);
    }

    /**
     * @param listener the listener to remove, not {@code null}
     */
    public void removeListener(ProjectIssuesListener listener)
    {
        listeners.remove(listener);
    }

    /**
     * Binds the store to a server project, or to another one. All data is dropped, all tickets are void.
     *
     * @param newMapping the new mapping, or {@code null} when the project is no longer bound
     */
    public void bind(IssueMapping newMapping)
    {
        synchronized (lock)
        {
            binding++;
            mapping = newMapping;
            layers.clear();
            files.clear();
            dirty.clear();
            layersDirty = true;
        }
        publish();
    }

    /**
     * Records that another revision was checked out. Local files and the merge request belong to the old one
     * and are dropped; the branch issues stay, marked as stale, until the next refresh.
     */
    public void checkoutChanged()
    {
        synchronized (lock)
        {
            checkout++;
            markAllFilesDirty();
            files.clear();
            markStale(Layer.BASELINE);
            replaceLayer(Layer.MERGE_REQUEST, null);
        }
        publish();
    }

    /**
     * Records that the engine or its profile changed. Live results stay as stale ones until new ones arrive; the
     * files need new tickets, see {@link #ticketOf}.
     */
    public void engineChanged()
    {
        synchronized (lock)
        {
            engine++;
            files.replaceAll((path, file) -> file.withOldEngine());
            markAllFilesDirty();
        }
        publish();
    }

    /**
     * Starts a refresh of a layer. The results of refreshes of this layer started earlier will be dropped.
     *
     * @param layer the layer, not {@code null}
     * @return the ticket to hand in with the result, never {@code null}
     */
    public RefreshTicket startRefresh(Layer layer)
    {
        synchronized (lock)
        {
            return new RefreshTicket(layer, binding, checkout, refreshes.merge(layer, 1L, Long::sum));
        }
    }

    /**
     * Takes the result of a refresh. A result that is less complete than the current one of the same source does
     * not replace it; only when truncated results keep coming, one of a new analysis does. Issues that an accepted
     * incomplete result lacks stay as stale ones, and so do hotspots when the accepted result lacks them.
     *
     * @param ticket the ticket of the refresh, not {@code null}
     * @param issues the result, not {@code null}
     * @return what was done with the result, never {@code null}
     */
    public Acceptance acceptRefresh(RefreshTicket ticket, ServerIssues issues)
    {
        IssueMapping currentMapping;
        LayerData current;
        synchronized (lock)
        {
            if (!isCurrent(ticket) || mapping == null)
            {
                return Acceptance.OUTDATED;
            }
            currentMapping = mapping;
            current = layers.get(ticket.layer());
        }
        // Grouping thousands of issues does not need the lock; whatever changes the layer or the mapping meanwhile
        // voids the ticket.
        ServerIssues result = current != null ? issues.withHotspotsOf(current.issues()) : issues;
        LayerData next = current != null ? current.followedBy(result, currentMapping)
            : LayerData.of(result, currentMapping);
        boolean accepted = next.issues() == result;
        synchronized (lock)
        {
            if (!isCurrent(ticket))
            {
                return Acceptance.OUTDATED;
            }
            if (accepted)
            {
                replaceLayer(ticket.layer(), next);
            }
            else
            {
                layers.put(ticket.layer(), next);
                layersDirty = true;
            }
        }
        publish();
        return accepted ? Acceptance.ACCEPTED : Acceptance.KEPT_CURRENT;
    }

    /**
     * Records that a refresh failed. The current data stays and is marked as stale.
     *
     * @param ticket the ticket of the refresh, not {@code null}
     * @return what was done, never {@code null}
     */
    public Acceptance failRefresh(RefreshTicket ticket)
    {
        synchronized (lock)
        {
            if (!isCurrent(ticket))
            {
                return Acceptance.OUTDATED;
            }
            markStale(ticket.layer());
        }
        publish();
        return Acceptance.KEPT_CURRENT;
    }

    /**
     * @param layer the layer, not {@code null}
     * @return the project-relative paths of the files it has issues for, never {@code null}
     */
    public Set<String> issuePaths(Layer layer)
    {
        synchronized (lock)
        {
            LayerData data = layers.get(layer);
            return data != null ? Set.copyOf(data.byPath().keySet()) : Set.of();
        }
    }

    /**
     * Drops the issues of files a layer says nothing about any more. Everything else about the layer stays.
     *
     * @param layer the layer, not {@code null}
     * @param covered tells by the project-relative path which files it still covers, not {@code null}
     */
    public void retain(Layer layer, Predicate<String> covered)
    {
        synchronized (lock)
        {
            LayerData data = layers.get(layer);
            if (data == null)
            {
                return;
            }
            replaceLayer(layer, data.only(covered, mapping));
        }
        publish();
    }

    /** Drops the merge request issues: there is no merge request any more. Running refreshes of it are void. */
    public void clearMergeRequest()
    {
        synchronized (lock)
        {
            refreshes.merge(Layer.MERGE_REQUEST, 1L, Long::sum);
            replaceLayer(Layer.MERGE_REQUEST, null);
        }
        publish();
    }

    /**
     * Sets the current text of a locally changed file and awaits its live result. Until the result arrives, the
     * previous one is shown as stale. A file is added with its first text and stays until {@link #closeFile}. A
     * deleted file that gets a text is another file: nothing known about the deleted one is used for it.
     *
     * @param path the project-relative path, not {@code null}
     * @param text the text, not {@code null}
     * @param changedLines the 1-based lines changed against the base, or {@code null} when unknown; needed only
     *     when the analysed text cannot be read
     * @return the ticket for the results of this text, never {@code null}
     */
    public FileTicket textChanged(String path, SourceText text, Set<Integer> changedLines)
    {
        return setText(path, Objects.requireNonNull(text), changedLines != null ? Set.copyOf(changedLines) : null);
    }

    /**
     * Records that a file was deleted locally: its server issues are hidden.
     *
     * @param path the project-relative path, not {@code null}
     */
    public void fileDeleted(String path)
    {
        setText(path, null, null);
    }

    /**
     * Forgets the local state of a file, for example because it is no longer changed. The server's issues are
     * shown as reported again, results on the way are dropped.
     *
     * @param path the project-relative path, not {@code null}
     */
    public void closeFile(String path)
    {
        synchronized (lock)
        {
            WorkingFile file = files.remove(path);
            if (file == null)
            {
                return;
            }
            dirty.add(path);
            markOwnersDirty(file);
        }
        publish();
    }

    /**
     * Gives a ticket for the current text of a file.
     *
     * @param path the project-relative path, not {@code null}
     * @return the ticket, or empty when the file was not added
     */
    public Optional<FileTicket> ticketOf(String path)
    {
        synchronized (lock)
        {
            return Optional.ofNullable(files.get(path)).map(this::ticket);
        }
    }

    /**
     * Takes a complete live result of the current text.
     *
     * @param ticket the ticket of the text, not {@code null}
     * @param analysis the result, not {@code null}
     * @return what was done with the result, never {@code null}
     */
    public Acceptance acceptLive(FileTicket ticket, LiveAnalysis analysis)
    {
        return updateLive(ticket, LiveState.COMPLETE, Objects.requireNonNull(analysis));
    }

    /**
     * Records that the current text has no complete live result: the engine failed or the text does not parse.
     * The previous result stays as a stale one.
     *
     * @param ticket the ticket of the text, not {@code null}
     * @return what was done, never {@code null}
     */
    public Acceptance failLive(FileTicket ticket)
    {
        return updateLive(ticket, LiveState.FAILED, null);
    }

    /**
     * Records that a file is not analysed live. The server's issues are only moved to their current lines.
     *
     * @param ticket the ticket of the text, not {@code null}
     * @return what was done, never {@code null}
     */
    public Acceptance skipLive(FileTicket ticket)
    {
        return updateLive(ticket, LiveState.NOT_ANALYSED, null);
    }

    /**
     * Takes the file as the analysis of a layer saw it. Must be called for every added file and every
     * loaded layer, also when the text cannot be read; until then the file is pending. Edits of the current text
     * do not outdate it, a layer of another analysis does.
     *
     * @param ticket a ticket of the file, not {@code null}
     * @param layer the layer, not {@code null}
     * @param analysed the file with the identity of that analysis, not {@code null}
     * @return what was done with it, never {@code null}
     */
    public Acceptance acceptAnalysed(FileTicket ticket, Layer layer, AnalysedFile analysed)
    {
        synchronized (lock)
        {
            WorkingFile file = files.get(ticket.path());
            LayerData data = layers.get(layer);
            if (!isCurrent(ticket, file)
                || data != null && !Objects.equals(data.issues().analysisId(), analysed.analysisId()))
            {
                return Acceptance.OUTDATED;
            }
            String previousPath = analysedPath(file, layer);
            WorkingFile updated = file.withAnalysed(layer, analysed);
            files.put(ticket.path(), updated);
            dirty.add(ticket.path());
            if (!previousPath.equals(analysed.path()) || file.analysed(layer).presence() != analysed.presence())
            {
                markOwnersDirty(file);
                markOwnersDirty(updated);
            }
        }
        publish();
        return Acceptance.ACCEPTED;
    }

    private FileTicket setText(String path, SourceText text, Set<Integer> changedLines)
    {
        FileTicket ticket;
        synchronized (lock)
        {
            WorkingFile file = files.get(path);
            boolean presenceChanged = file == null || file.deleted() != (text == null);
            boolean known = file != null && (text == null || !file.deleted());
            WorkingFile base = known ? file : WorkingFile.added(path, ++lastLifetime);
            WorkingFile updated = text != null ? base.withText(text, changedLines) : base.withoutText();
            files.put(path, updated);
            dirty.add(path);
            if (presenceChanged)
            {
                if (file != null)
                {
                    markOwnersDirty(file);
                }
                markOwnersDirty(updated);
            }
            ticket = ticket(updated);
        }
        publish();
        return ticket;
    }

    private Acceptance updateLive(FileTicket ticket, LiveState state, LiveAnalysis analysis)
    {
        synchronized (lock)
        {
            WorkingFile file = files.get(ticket.path());
            if (!isCurrent(ticket, file) || file.stamp() != ticket.stamp() || file.deleted())
            {
                return Acceptance.OUTDATED;
            }
            files.put(ticket.path(),
                state == LiveState.FAILED ? file.withFailedLive() : file.withLive(state, analysis));
            dirty.add(ticket.path());
        }
        publish();
        return Acceptance.ACCEPTED;
    }

    private FileTicket ticket(WorkingFile file)
    {
        return new FileTicket(file.path(), binding, checkout, engine, file.lifetime(), file.stamp());
    }

    private boolean isCurrent(RefreshTicket ticket)
    {
        return ticket.binding() == binding && ticket.checkout() == checkout
            && ticket.refresh() == refreshes.get(ticket.layer());
    }

    /** Checks everything but the stamp of the text. */
    private boolean isCurrent(FileTicket ticket, WorkingFile file)
    {
        return file != null && ticket.binding() == binding && ticket.checkout() == checkout
            && ticket.engine() == engine && ticket.lifetime() == file.lifetime();
    }

    private void replaceLayer(Layer layer, LayerData data)
    {
        if (data == null && !layers.containsKey(layer))
        {
            return;
        }
        LayerData old = data != null ? layers.put(layer, data) : layers.remove(layer);
        dirty.addAll(LayerData.differingPaths(old, data));
        // The analysis and the completeness matter to every file with a local state.
        markAllFilesDirty();
        layersDirty = true;
    }

    private void markStale(Layer layer)
    {
        if (layers.computeIfPresent(layer, (key, data) -> data.asStale()) != null)
        {
            layersDirty = true;
        }
    }

    private void markAllFilesDirty()
    {
        files.values().forEach(file -> dirty.addAll(pathsOf(file)));
    }

    /** A file that appears, disappears or turns out to be renamed may take issues over from another path. */
    private void markOwnersDirty(WorkingFile file)
    {
        Set<String> paths = pathsOf(file);
        dirty.addAll(paths);
        for (WorkingFile other : files.values())
        {
            if (!Collections.disjoint(paths, pathsOf(other)))
            {
                dirty.add(other.path());
            }
        }
    }

    /** Collects every path whose issues a file may show. */
    private static Set<String> pathsOf(WorkingFile file)
    {
        Set<String> paths = new HashSet<>();
        paths.add(file.path());
        for (Layer layer : Layer.values())
        {
            paths.add(file.analysed(layer).path());
        }
        return paths;
    }

    private void publish()
    {
        synchronized (lock)
        {
            if (publishing)
            {
                return;
            }
            publishing = true;
        }
        try
        {
            executor.execute(this::publishAll);
        }
        catch (RejectedExecutionException e)
        {
            stopPublishing();
            throw e;
        }
    }

    private void stopPublishing()
    {
        synchronized (lock)
        {
            publishing = false;
        }
    }

    /** Publishes until nothing is left to merge. A failure of one file or listener does not stop the others. */
    private void publishAll()
    {
        List<RuntimeException> failures = new ArrayList<>();
        boolean finished = false;
        try
        {
            Batch batch = nextBatch();
            while (batch != null)
            {
                publish(batch, failures);
                batch = nextBatch();
            }
            finished = true;
        }
        finally
        {
            if (!finished)
            {
                stopPublishing();
            }
        }
        if (!failures.isEmpty())
        {
            RuntimeException first = failures.get(0);
            failures.stream().skip(1).filter(other -> other != first).forEach(first::addSuppressed);
            throw first;
        }
    }

    private void publish(Batch batch, List<RuntimeException> failures)
    {
        Map<String, Optional<FileIssues>> results = new HashMap<>();
        batch.inputs().forEach((path, input) ->
        {
            try
            {
                results.put(path, input.map(FileMerger::merge));
            }
            catch (RuntimeException e)
            {
                failures.add(e);
            }
        });
        List<MergedIssue> withoutFile = batch.layersDirty() ? mergeWithoutFile(batch) : null;
        Set<String> changed = new HashSet<>();
        ProjectIssuesSnapshot snapshot = replaceMerged(batch, results, withoutFile, changed);
        if (snapshot == null)
        {
            return;
        }
        for (ProjectIssuesListener listener : listeners)
        {
            try
            {
                listener.issuesChanged(snapshot, Set.copyOf(changed));
            }
            catch (RuntimeException e)
            {
                failures.add(e);
            }
        }
    }

    /**
     * Collects what has to be merged and clears the marks.
     *
     * @return the work, or {@code null} when there is none and the publishing run ends
     */
    private Batch nextBatch()
    {
        synchronized (lock)
        {
            if (dirty.isEmpty() && !layersDirty)
            {
                publishing = false;
                return null;
            }
            Map<Layer, Map<String, String>> owners = new EnumMap<>(Layer.class);
            for (Layer layer : Layer.values())
            {
                owners.put(layer, owners(layer));
            }
            Map<String, Optional<FileMergeInput>> inputs = new HashMap<>();
            for (String path : dirty)
            {
                inputs.put(path, input(path, owners));
            }
            Batch batch = new Batch(binding, inputs, layersDirty, mapping, layers.get(Layer.BASELINE),
                layers.get(Layer.MERGE_REQUEST));
            dirty.clear();
            layersDirty = false;
            return batch;
        }
    }

    /**
     * Finds the current file for every path of the analysed revision that has a local state.
     *
     * <p>A path belongs to the file still at it, else to the file renamed from it, else to its deleted file.
     */
    private Map<String, String> owners(Layer layer)
    {
        Map<String, String> owners = new HashMap<>();
        Map<String, Integer> ranks = new HashMap<>();
        for (WorkingFile file : files.values())
        {
            if (file.analysed(layer).presence() == AnalysedFile.Presence.ABSENT)
            {
                continue;
            }
            String path = analysedPath(file, layer);
            int rank = file.deleted() ? 1 : path.equals(file.path()) ? 3 : 2;
            int best = ranks.getOrDefault(path, 0);
            if (rank > best || rank == best && file.path().compareTo(owners.get(path)) < 0)
            {
                ranks.put(path, rank);
                owners.put(path, file.path());
            }
        }
        return owners;
    }

    /**
     * Finds the path of a file at the revision a layer was analysed at. As long as only the path at an earlier
     * revision is known, the new one may already contain the local rename: then it has issues at the current path.
     */
    private String analysedPath(WorkingFile file, Layer layer)
    {
        AnalysedFile analysed = file.analysed(layer);
        LayerData data = layers.get(layer);
        boolean renamed = data != null && !Objects.equals(analysed.analysisId(), data.issues().analysisId())
            && !data.at(file.path()).all().isEmpty();
        return renamed ? file.path() : analysed.path();
    }

    /** Builds the inputs of one file; empty when there is nothing to show for the path. */
    private Optional<FileMergeInput> input(String path, Map<Layer, Map<String, String>> owners)
    {
        WorkingFile file = files.get(path);
        ServerLayer baseline = serverLayer(Layer.BASELINE, path, file, owners.get(Layer.BASELINE));
        ServerLayer mergeRequest = serverLayer(Layer.MERGE_REQUEST, path, file, owners.get(Layer.MERGE_REQUEST));
        if (file != null)
        {
            return Optional.of(new FileMergeInput(path, file.text(), file.deleted(), file.liveState(), file.live(),
                file.liveChangedLines(), baseline, mergeRequest));
        }
        boolean empty = (baseline == null || baseline.issues().isEmpty())
            && (mergeRequest == null || mergeRequest.issues().isEmpty());
        return empty ? Optional.empty() : Optional.of(new FileMergeInput(path, null, false,
            LiveState.NOT_ANALYSED, null, null, baseline, mergeRequest));
    }

    private ServerLayer serverLayer(Layer layer, String path, WorkingFile file, Map<String, String> owners)
    {
        LayerData data = layers.get(layer);
        if (data == null)
        {
            return null;
        }
        String analysisId = data.issues().analysisId();
        String analysedPath = file != null ? analysedPath(file, layer) : path;
        boolean owned = path.equals(owners.getOrDefault(analysedPath, path));
        if (!owned)
        {
            // The issues of the analysed path are shown at another file; for this one the code is new.
            return new ServerLayer(ListedIssues.EMPTY, data.accountsForAll(), AnalysedFile.absent(path, analysisId));
        }
        AnalysedFile analysed = file != null ? file.analysed(layer) : AnalysedFile.unavailable(path, analysisId);
        if (!Objects.equals(analysed.analysisId(), analysisId))
        {
            analysed = AnalysedFile.pending(analysedPath, analysisId);
        }
        return new ServerLayer(data.at(analysedPath), data.accountsForAll(), analysed);
    }

    private static List<MergedIssue> mergeWithoutFile(Batch batch)
    {
        if (batch.mapping() == null)
        {
            return List.of();
        }
        return FileMerger.mergeWithoutFile(withoutFile(batch.baseline()), withoutFile(batch.mergeRequest()),
            batch.mapping()::placeWithoutFile);
    }

    private static ListedIssues withoutFile(LayerData data)
    {
        return data != null ? data.withoutFile() : ListedIssues.EMPTY;
    }

    /**
     * Puts the results of a batch into the published snapshot. A file touched again meanwhile is no exception: the
     * snapshot then shows the state the batch was taken from, and the marked file follows in the next one.
     *
     * @param batch the merged work, not {@code null}
     * @param results the merged files, empty for a path without anything to show, not {@code null}
     * @param withoutFile the merged issues without a file, or {@code null} when they did not change
     * @param changed receives the paths that differ from the previous snapshot, not {@code null}
     * @return the new snapshot, or {@code null} when nothing changed or the binding is another one by now
     */
    private ProjectIssuesSnapshot replaceMerged(Batch batch, Map<String, Optional<FileIssues>> results,
        List<MergedIssue> withoutFile, Set<String> changed)
    {
        synchronized (lock)
        {
            if (batch.binding() != binding)
            {
                return null;
            }
            boolean sameBinding = mergedBinding == binding;
            SortedMap<String, FileIssues> all = new TreeMap<>();
            if (sameBinding)
            {
                all.putAll(merged.files());
            }
            else
            {
                changed.addAll(merged.files().keySet());
            }
            results.forEach((path, result) ->
            {
                FileIssues file = result.orElse(null);
                FileIssues previous = file != null ? all.put(path, file) : all.remove(path);
                if (!Objects.equals(previous, file))
                {
                    changed.add(path);
                }
            });
            if (changed.isEmpty() && !batch.layersDirty())
            {
                return null;
            }
            merged = new ProjectIssuesSnapshot(merged.version() + 1, all,
                withoutFile != null ? withoutFile : merged.withoutFile(), status(batch.baseline()),
                status(batch.mergeRequest()));
            mergedBinding = binding;
            return merged;
        }
    }

    private static LayerStatus status(LayerData data)
    {
        return data != null ? data.status() : LayerStatus.NOT_LOADED;
    }

    /**
     * The immutable inputs of one publishing step.
     *
     * @param binding the generation of the binding
     * @param inputs the inputs of the files to merge, empty for a path without anything to show
     * @param layersDirty whether the layer states or the issues without a file changed
     * @param mapping the mapping, {@code null} when the project is not bound
     * @param baseline the branch issues, {@code null} when they are not loaded
     * @param mergeRequest the merge request issues, {@code null} when there are none
     */
    private record Batch(long binding, Map<String, Optional<FileMergeInput>> inputs, boolean layersDirty,
        IssueMapping mapping, LayerData baseline, LayerData mergeRequest)
    {
    }
}
