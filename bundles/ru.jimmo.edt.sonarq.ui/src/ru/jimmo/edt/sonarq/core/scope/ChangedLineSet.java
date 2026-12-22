/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.HistogramDiff;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;
import ru.jimmo.edt.sonarq.core.merge.SourceText;

/** Finds the lines of one file the user added or changed. */
public final class ChangedLineSet
{
    private ChangedLineSet()
    {
    }

    /**
     * Compares a text with the file at the merge base.
     *
     * @param projectFolder the folder of the project, not {@code null}
     * @param changes the changes of the project, not {@code null}
     * @param path the project-relative path of the file, not {@code null}
     * @param current its current text, saved or not, not {@code null}
     * @return the 1-based numbers of changed lines, all lines for a new file; empty when they are not known
     */
    public static Optional<Set<Integer>> of(Path projectFolder, LocalChanges changes, String path,
        SourceText current)
    {
        if (!changes.isKnown())
        {
            return Optional.empty();
        }
        LocalChange change = changes.files().get(path);
        String oldPath = change != null ? change.oldPath() : path;
        if (oldPath == null)
        {
            return Optional.of(lines(1, current.size()));
        }
        Optional<RepositoryFacts> facts = RepositoryFacts.read(projectFolder);
        if (facts.isEmpty())
        {
            return Optional.empty();
        }
        String prefix = facts.get().prefix();
        GitBlob old = GitBlob.read(facts.get(), changes.mergeBase(),
            prefix.isEmpty() ? oldPath : prefix + '/' + oldPath);
        return switch (old.state())
        {
            case PRESENT -> Optional.of(difference(SourceText.of(old.text()), current));
            case ABSENT -> Optional.of(lines(1, current.size()));
            case UNAVAILABLE -> Optional.empty();
        };
    }

    /**
     * @param old the old text, not {@code null}
     * @param current the current text, not {@code null}
     * @return the 1-based numbers of lines of the current text that are not in the old one, never {@code null}
     */
    static Set<Integer> difference(SourceText old, SourceText current)
    {
        Set<Integer> changed = new TreeSet<>();
        for (Edit edit : new HistogramDiff().diff(RawTextComparator.DEFAULT, raw(old), raw(current)))
        {
            changed.addAll(lines(edit.getBeginB() + 1, edit.getEndB()));
        }
        return changed;
    }

    /** Ends every line in the same way, so that only the content is compared. */
    private static RawText raw(SourceText text)
    {
        StringBuilder joined = new StringBuilder();
        for (int line = 1; line <= text.size(); line++)
        {
            joined.append(text.line(line)).append('\n');
        }
        return new RawText(joined.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static Set<Integer> lines(int first, int last)
    {
        Set<Integer> lines = new TreeSet<>();
        for (int line = first; line <= last; line++)
        {
            lines.add(Integer.valueOf(line));
        }
        return lines;
    }
}
