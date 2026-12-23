/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.scope.GitBlob;
import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.scope.LocalChange;
import ru.jimmo.edt.sonarq.core.serverdata.AnalysedText.State;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;
import ru.jimmo.edt.sonarq.ui.session.LayerTexts.OldText;

/**
 * The texts a check of the whole project saw. The analyzer reads the files of the user, who goes on working, so the
 * modules are stamped right before it starts and once more after it has ended. A module that differs then was seen by
 * the analyzer in an unknown state: the check does not cover it, and here it counts as one that did not exist.
 *
 * <p>Of a covered module the present text is given as long as it is the same one. Of the others, those that differed
 * from git are kept from the start of the analyzer, and git has the rest.
 */
final class CheckedTexts implements OldTexts
{
    private static final String MODULE_SUFFIX = ".bsl"; //$NON-NLS-1$

    /** The time of a file is less exact than the clock, down to two seconds on some disks. */
    private static final Duration FILE_TIME_ERROR = Duration.ofSeconds(2);

    /** More modules written at once come from git, which then has their texts. */
    private static final int MAX_WRITTEN = 200;

    /** Of more modules changed since an earlier session the old texts are not looked for. */
    private static final int MAX_OUTDATED = 200;

    /** So many texts are read when a check comes back; the others are read when they are asked for. */
    static final int MAX_READ_AT_ONCE = 200;

    private final SessionHost host;

    private final Instant startedAt;

    private final ModuleStamps stamps;

    /** What was checked out, {@code null} when it is not known. */
    private final GitHead head;

    private final Map<String, SourceText> kept;

    /** The modules written, created or deleted while the analyzer worked. */
    private final Set<String> unseen;

    /** Those of them that exist. */
    private final Set<String> uncovered;

    /** The modules that were changed before the list came back from the disk. */
    private final Map<String, Outdated> outdated;

    /** The texts of the modules that were open when the list came back. */
    private final Map<String, SourceText> ready;

    private CheckedTexts(SessionHost host, Instant startedAt, ModuleStamps stamps, GitHead head,
        Map<String, SourceText> kept, Set<String> unseen, Set<String> uncovered, Map<String, Outdated> outdated,
        Map<String, SourceText> ready)
    {
        this.host = host;
        this.startedAt = startedAt;
        this.stamps = stamps;
        this.head = head;
        this.kept = Map.copyOf(kept);
        this.unseen = Set.copyOf(unseen);
        this.uncovered = Set.copyOf(uncovered);
        this.outdated = Map.copyOf(outdated);
        this.ready = Map.copyOf(ready);
    }

    /**
     * Stamps the modules and keeps the texts that may be lost later. To be called right before the analyzer starts.
     * Slow.
     *
     * @param host the project, not {@code null}
     * @param changed the paths of the files that differed from git when the check was asked for, not {@code null}
     * @param requestedAt when it was asked for; files written since then are kept too, not {@code null}
     * @param monitor cancels the work, not {@code null}
     * @return the texts, never {@code null}
     * @throws IOException if the project cannot be read
     */
    static CheckedTexts start(SessionHost host, Collection<String> changed, Instant requestedAt,
        IProgressMonitor monitor) throws IOException
    {
        Instant start = Instant.now();
        ModuleStamps stamps = ModuleStamps.take(host.folder(), monitor);
        Set<String> wanted = changed.stream().filter(path -> path.endsWith(MODULE_SUFFIX)).collect(Collectors.toSet());
        List<String> written = stamps.writtenSince(requestedAt.minus(FILE_TIME_ERROR));
        if (written.size() <= MAX_WRITTEN)
        {
            wanted.addAll(written);
        }
        Map<String, SourceText> texts = new HashMap<>();
        for (String path : wanted)
        {
            host.read(path).map(SourceText::of).ifPresent(text -> texts.put(path, text));
        }
        GitHead head = GitHead.read(host.folder()).orElse(null);
        return new CheckedTexts(host, start, stamps, head, texts, Set.of(), Set.of(), Map.of(), Map.of());
    }

    /**
     * Compares the modules with those of a check of an earlier session, see {@link #compareWithPresent}. Slow.
     *
     * @param host the project, not {@code null}
     * @param stored the check, not {@code null}
     * @param withIssues the project-relative paths of the files with issues, not {@code null}
     * @param open the paths of the modules open in editors, not {@code null}
     * @param monitor cancels the work, not {@code null}
     * @return the texts of the modules the check still covers, never {@code null}
     * @throws IOException if the project cannot be read
     */
    static CheckedTexts restore(SessionHost host, StoredCheck stored, Set<String> withIssues, Set<String> open,
        IProgressMonitor monitor) throws IOException
    {
        return new CheckedTexts(host, stored.startedAt(), ModuleStamps.restore(host.folder(), stored.modules()),
            stored.head(), Map.of(), Set.of(), Set.of(), Map.of(), Map.of())
                .compareWithPresent(withIssues, open, stored.kept(), monitor);
    }

    /**
     * Compares the modules with those the check saw. A module that is another one now stays covered only if it has
     * issues and its checked text is still known; of the rest the check knows nothing. Slow.
     *
     * @param withIssues the project-relative paths of the files with issues, not {@code null}
     * @param open the paths of the modules open in editors, not {@code null}
     * @param notInGit the paths of the modules whose checked text only the present file has, not {@code null}
     * @param monitor cancels the work, not {@code null}
     * @return the texts of the modules the check still covers, never {@code null}
     * @throws IOException if the project cannot be read
     */
    CheckedTexts compareWithPresent(Set<String> withIssues, Set<String> open, Collection<String> notInGit,
        IProgressMonitor monitor) throws IOException
    {
        ModuleStamps seen = stamps.only(this::covers);
        ModuleStamps.Present present = seen.compareWithPresent(withIssues, monitor);
        Map<String, SourceText> texts = new HashMap<>(kept);
        outdated.forEach((path, known) -> texts.put(path, known.old()));
        Comparator<String> openFirst =
            Comparator.comparing((String path) -> !open.contains(path)).thenComparing(Comparator.naturalOrder());
        Map<String, Outdated> changed = new HashMap<>();
        List<String> candidates = present.different().stream()
            .filter(path -> seen.has(path) && withIssues.contains(path)).sorted(openFirst)
            .limit(MAX_OUTDATED).toList();
        for (String path : candidates)
        {
            check(monitor);
            SourceText old = texts.containsKey(path) ? texts.get(path) : readFromGit(path);
            SourceText now = old != null ? host.read(path).map(SourceText::of).orElse(null) : null;
            if (now != null)
            {
                changed.put(path, new Outdated(old, now));
            }
        }
        // They may change at any moment, and git does not have the texts of the kept ones.
        List<String> soon = Stream.concat(open.stream(), notInGit.stream()).distinct()
            .filter(path -> present.same().contains(path) && !texts.containsKey(path))
            .sorted(Comparator.comparing((String path) -> !open.contains(path))
                .thenComparing(path -> !withIssues.contains(path)).thenComparing(Comparator.naturalOrder()))
            .limit(MAX_READ_AT_ONCE).toList();
        for (String path : soon)
        {
            check(monitor);
            SourceText text = readPresent(path);
            if (text != null)
            {
                texts.put(path, text);
            }
        }
        Set<String> missed = new HashSet<>(present.different());
        missed.removeAll(changed.keySet());
        Set<String> covered = new HashSet<>(present.same());
        covered.addAll(changed.keySet());
        texts.keySet().retainAll(covered);
        Map<String, SourceText> ready = new HashMap<>(texts);
        ready.keySet().retainAll(open);
        return new CheckedTexts(host, startedAt, seen.only(covered::contains), head, texts, missed, missed, changed,
            ready);
    }

    private static void check(IProgressMonitor monitor)
    {
        if (monitor.isCanceled())
        {
            throw new OperationCanceledException();
        }
    }

    /**
     * @param conditions what else the result depends on, not {@code null}
     * @param issues the accepted issues, not {@code null}
     * @return the check in a form for the disk, never {@code null}
     */
    StoredCheck toStored(CheckConditions conditions, ServerIssues issues)
    {
        return new StoredCheck(conditions, head, startedAt, stamps.toStored(this::covers),
            kept.keySet().stream().filter(this::covers).toList(), issues);
    }

    /**
     * Finds out what the check does not cover. To be called after the analyzer has ended. Slow.
     *
     * @param monitor cancels the work, not {@code null}
     * @return the texts of the covered modules, never {@code null}
     * @throws IOException if the project cannot be read
     */
    CheckedTexts end(IProgressMonitor monitor) throws IOException
    {
        ModuleStamps now = ModuleStamps.take(host.folder(), monitor);
        Set<String> different = stamps.differing(now);
        Set<String> present = new HashSet<>(different);
        present.removeIf(path -> !now.has(path));
        return new CheckedTexts(host, startedAt, stamps, head, kept, different, present, Map.of(),
            Map.of());
    }

    /**
     * @param path the project-relative path, not {@code null}
     * @return whether the module was the same during the whole check
     */
    boolean covers(String path)
    {
        return !unseen.contains(path);
    }

    /**
     * @param path the project-relative path, not {@code null}
     * @return whether it is a module the check saw and still knows something about
     */
    boolean knows(String path)
    {
        return stamps.has(path) && covers(path);
    }

    @Override
    public Map<String, Outdated> outdated()
    {
        return outdated;
    }

    @Override
    public Map<String, SourceText> ready()
    {
        return ready;
    }

    /**
     * @return the paths of the modules whose present text the check did not see, so that its silence proves nothing for
     *     them, never {@code null}
     */
    Set<String> unchecked()
    {
        Set<String> paths = new HashSet<>(uncovered);
        paths.addAll(outdated.keySet());
        return paths;
    }

    @Override
    public Set<String> uncovered()
    {
        return uncovered;
    }

    @Override
    public String analysisId()
    {
        return "check " + startedAt; //$NON-NLS-1$
    }

    @Override
    public OldText read(String path, LocalChange change, IProgressMonitor monitor)
    {
        OldText text = read(path);
        if (text.state() == State.ABSENT && change != null && change.kind() == LocalChange.Kind.RENAMED)
        {
            OldText old = read(change.oldPath());
            return old.state() != State.ABSENT ? old : text;
        }
        return text;
    }

    private OldText read(String path)
    {
        if (!knows(path))
        {
            return new OldText(path, State.ABSENT, null);
        }
        SourceText known = kept.get(path);
        if (known == null)
        {
            known = readPresent(path);
        }
        if (known == null)
        {
            known = readFromGit(path);
        }
        return new OldText(path, known != null ? State.PRESENT : State.UNAVAILABLE, known);
    }

    private SourceText readPresent(String path)
    {
        SourceText text = stamps.isCurrent(path) ? host.read(path).map(SourceText::of).orElse(null) : null;
        // The file may be written at any moment.
        return text != null && stamps.isCurrent(path) ? text : null;
    }

    /** Git may have another text than the check saw, for example when nobody had noticed a change. */
    private SourceText readFromGit(String path)
    {
        String commit = head != null ? head.commit() : null;
        Optional<RepositoryFacts> repository = commit != null ? RepositoryFacts.read(host.folder()) : Optional.empty();
        if (repository.isEmpty())
        {
            return null;
        }
        String prefix = repository.get().prefix();
        String inRepository = prefix.isEmpty() || prefix.endsWith("/") ? prefix + path //$NON-NLS-1$
            : prefix + '/' + path;
        GitBlob blob = GitBlob.read(repository.get(), commit, inRepository);
        return blob.state() == GitBlob.State.PRESENT && stamps.hasText(path, blob.text()) ? SourceText.of(blob.text())
            : null;
    }
}
