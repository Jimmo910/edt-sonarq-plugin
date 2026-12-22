/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.scope.GitBlob;
import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.scope.LocalChange;
import ru.jimmo.edt.sonarq.core.serverdata.AnalysedText.State;
import ru.jimmo.edt.sonarq.ui.session.LayerTexts.OldText;

/**
 * The texts a check of the whole project saw. A file that was not written since is the same now. Of the others, those
 * that differed from git are kept from the start of the check, and git has the rest.
 */
final class CheckedTexts implements OldTexts
{
    private static final String MODULE_SUFFIX = ".bsl"; //$NON-NLS-1$

    /** The time of a file is less exact than the clock, down to two seconds on some disks. */
    private static final Duration FILE_TIME_ERROR = Duration.ofSeconds(2);

    private final SessionHost host;

    private final Instant startedAt;

    /** What was checked out, {@code null} when git cannot tell the text of a file that is not kept. */
    private final String commit;

    private final Map<String, SourceText> kept;

    private CheckedTexts(SessionHost host, Instant startedAt, String commit, Map<String, SourceText> kept)
    {
        this.host = host;
        this.startedAt = startedAt;
        this.commit = commit;
        this.kept = kept;
    }

    /**
     * Keeps what may be lost later. To be called right before the check. Slow.
     *
     * @param host the project, not {@code null}
     * @param changed the paths of the files that differ from git, or {@code null} when they are not known
     * @return the texts, never {@code null}
     */
    static CheckedTexts keep(SessionHost host, Collection<String> changed)
    {
        Instant start = Instant.now();
        Map<String, SourceText> texts = new HashMap<>();
        if (changed != null)
        {
            changed.stream().filter(path -> path.endsWith(MODULE_SUFFIX))
                .forEach(path -> host.read(path).map(SourceText::of).ifPresent(text -> texts.put(path, text)));
        }
        String commit = changed == null ? null : GitHead.read(host.folder()).map(GitHead::commit).orElse(null);
        return new CheckedTexts(host, start, commit, Map.copyOf(texts));
    }

    Instant startedAt()
    {
        return startedAt;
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
        SourceText known = kept.get(path);
        if (known == null && isOlder(host.folder().resolve(path)))
        {
            known = host.read(path).map(SourceText::of).orElse(null);
        }
        if (known != null)
        {
            return new OldText(path, State.PRESENT, known);
        }
        Optional<RepositoryFacts> repository =
            commit != null ? RepositoryFacts.read(host.folder()) : Optional.empty();
        if (repository.isEmpty())
        {
            return new OldText(path, State.UNAVAILABLE, null);
        }
        String prefix = repository.get().prefix();
        String inRepository = prefix.isEmpty() || prefix.endsWith("/") ? prefix + path //$NON-NLS-1$
            : prefix + '/' + path;
        GitBlob blob = GitBlob.read(repository.get(), commit, inRepository);
        return switch (blob.state())
        {
            case PRESENT -> new OldText(path, State.PRESENT, SourceText.of(blob.text()));
            case ABSENT -> new OldText(path, State.ABSENT, null);
            case UNAVAILABLE -> new OldText(path, State.UNAVAILABLE, null);
        };
    }

    /** Tells whether a file was surely not written since the start of the check. */
    private boolean isOlder(Path file)
    {
        try
        {
            return Files.getLastModifiedTime(file).toInstant().isBefore(startedAt.minus(FILE_TIME_ERROR));
        }
        catch (IOException e)
        {
            return false;
        }
    }
}
