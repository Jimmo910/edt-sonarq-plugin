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
        return issues.issues().stream().anyMatch(merged -> IssueMarkers.hasLine(merged.place()));
    }

    /**
     * Builds the problems of a module. Only issues whose line is proven for this very text are taken: a line is
     * verified against the text the issues belong to, or the server's hash of the line fits.
     *
     * @param issues the issues, not {@code null}
     * @param saved the saved text of the module, not {@code null}
     * @return the problems in {@link #ORDER}, each once, never {@code null}
     */
    static List<EdtProblem> of(FileIssues issues, String saved)
    {
        SourceText text = SourceText.of(saved);
        if (issues.text() != null && !issues.text().sameLines(text))
        {
            return List.of();
        }
        TextOffsets offsets = TextOffsets.of(saved);
        // The store complains about equal markers.
        return issues.issues().stream().filter(merged -> isProven(merged, issues, text))
            .map(merged -> problemOf(merged.issue(), offsets)).flatMap(Optional::stream).distinct().sorted(ORDER)
            .toList();
    }

    private static boolean isProven(MergedIssue merged, FileIssues issues, SourceText text)
    {
        SonarIssue issue = merged.issue();
        if (merged.stale() || !text.has(issue.line()))
        {
            return false;
        }
        if (merged.place() == IssuePlace.LINE && issues.text() != null)
        {
            return true;
        }
        return IssueMarkers.hasLine(merged.place()) && !issue.lineHash().isEmpty()
            && issue.lineHash().equals(text.hash(issue.line()));
    }

    private static Optional<EdtProblem> problemOf(SonarIssue issue, TextOffsets offsets)
    {
        return offsets.locate(issue.line(), issue.range()).map(range -> new EdtProblem(issue.line(), range.start(),
            range.length(), EdtProblem.Level.of(issue.severity()), IssueMarkers.displayMessage(issue)));
    }
}
