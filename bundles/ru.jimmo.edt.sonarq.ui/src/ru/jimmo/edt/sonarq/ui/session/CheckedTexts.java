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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.scope.GitBlob;
import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.scope.LocalChange;
import ru.jimmo.edt.sonarq.core.serverdata.AnalysedText.State;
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

    private final SessionHost host;

    private final Instant startedAt;

    private final ModuleStamps stamps;

    /** What was checked out, {@code null} when it is not known. */
    private final String commit;

    private final Map<String, SourceText> kept;

    /** The modules written, created or deleted while the analyzer worked. */
    private final Set<String> unseen;

    /** Those of them that exist. */
    private final Set<String> uncovered;

    private CheckedTexts(CheckedTexts started, Set<String> unseen, Set<String> uncovered)
    {
        this.host = started.host;
        this.startedAt = started.startedAt;
        this.stamps = started.stamps;
        this.commit = started.commit;
        this.kept = started.kept;
        this.unseen = Set.copyOf(unseen);
        this.uncovered = Set.copyOf(uncovered);
    }

    private CheckedTexts(SessionHost host, Instant startedAt, ModuleStamps stamps, String commit,
        Map<String, SourceText> kept)
    {
        this.host = host;
        this.startedAt = startedAt;
        this.stamps = stamps;
        this.commit = commit;
        this.kept = Map.copyOf(kept);
        this.unseen = Set.of();
        this.uncovered = Set.of();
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
        String commit = GitHead.read(host.folder()).map(GitHead::commit).orElse(null);
        return new CheckedTexts(host, start, stamps, commit, texts);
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
        return new CheckedTexts(this, different, present);
    }

    /**
     * @param path the project-relative path, not {@code null}
     * @return whether the module was the same during the whole check
     */
    boolean covers(String path)
    {
        return !unseen.contains(path);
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
        if (!stamps.has(path) || !covers(path))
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
