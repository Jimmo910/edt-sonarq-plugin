/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;
import ru.jimmo.edt.sonarq.ui.markers.TextOffsets;

/** Chooses the issues of a module that can be shown in EDT's view and puts them into words. */
final class ProblemList
{
    /** The order of the problems of a module, so that two lists can be compared. */
    static final Comparator<EdtProblem> ORDER = Comparator.comparingInt(EdtProblem::offset)
        .thenComparingInt(EdtProblem::length).thenComparing(EdtProblem::message).thenComparing(EdtProblem::level);

    /** The longest message. The index of EDT refuses too long values and then drops changes of EDT as well. */
    static final int MAX_MESSAGE = 1_000;

    private ProblemList()
    {
    }

    /**
     * Tells whether the text of a module has to be read at all.
     *
     * @param issues the issues of the module, not {@code null}
     * @return whether one of them may have a proven line
     */
    static boolean needsText(FileIssues issues)
    {
        return issues.text() != null
            && issues.issues().stream().anyMatch(merged -> merged.place() == IssuePlace.LINE);
    }

    /**
     * Builds the problems of a module. Only issues whose line the merge has verified against this very text are taken.
     * A fitting hash of the line is not enough: another copy of the statement may have come to the reported line.
     *
     * @param issues the issues, not {@code null}
     * @param saved the saved text of the module, not {@code null}
     * @return the problems in {@link #ORDER}, each once, never {@code null}
     */
    static List<EdtProblem> of(FileIssues issues, String saved)
    {
        SourceText text = SourceText.of(saved);
        if (issues.text() == null || !issues.text().sameLines(text))
        {
            return List.of();
        }
        TextOffsets offsets = TextOffsets.of(saved);
        // The store complains about equal markers.
        return issues.issues().stream().filter(merged -> isProven(merged, text))
            .map(merged -> problemOf(merged.issue(), offsets)).flatMap(Optional::stream).distinct().sorted(ORDER)
            .toList();
    }

    private static boolean isProven(MergedIssue merged, SourceText text)
    {
        return merged.place() == IssuePlace.LINE && !merged.stale() && text.has(merged.issue().line());
    }

    private static Optional<EdtProblem> problemOf(SonarIssue issue, TextOffsets offsets)
    {
        return offsets.locate(issue.line(), issue.range()).map(range -> new EdtProblem(issue.line(), range.start(),
            range.length(), EdtProblem.Level.of(issue.severity()), shorten(IssueMarkers.displayMessage(issue))));
    }

    private static String shorten(String message)
    {
        return message.length() <= MAX_MESSAGE ? message : message.substring(0, MAX_MESSAGE - 3) + "..."; //$NON-NLS-1$
    }
}
