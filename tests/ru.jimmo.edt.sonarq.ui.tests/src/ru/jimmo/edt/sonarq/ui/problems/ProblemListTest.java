/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssueId;
import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.Novelty;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.markers.IssueSamples;

/** Tests for {@link ProblemList}. */
public class ProblemListTest
{
    private static final String TEXT = "A = 1;\r\n\tB = 2;\r\nC = 3;\r\n";

    private static MergedIssue reported(String key, int line, String hash, boolean stale)
    {
        SonarIssue issue = new SonarIssue(key, "bsl:Rule", SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL,
            "p:a.bsl", key, line).withLocation(null, hash);
        return new MergedIssue(new IssueId(IssueOrigin.SERVER, key), "a.bsl", issue, IssueOrigin.SERVER,
            IssuePlace.REPORTED, line, null, Novelty.KNOWN, stale);
    }

    @Test
    public void namesTheSourceTheSeverityAndTheRule()
    {
        List<EdtProblem> problems = ProblemList.of(IssueSamples.file("a.bsl", TEXT, IssueSamples.issue("k",
            SonarSeverity.CRITICAL, IssuePlace.LINE, 2, new TextRange(2, 1, 2, 2), "anchor")), TEXT);
        assertEquals(List.of(new EdtProblem(2, TEXT.indexOf('B'), 1, EdtProblem.Level.CRITICAL,
            "SonarQube, " + Messages.IssueMarker_Critical + ": message of k [bsl:Rule]")), problems);
    }

    @Test
    public void aBlockerIsNotABlockingProblemOfEdt()
    {
        assertEquals(EdtProblem.Level.CRITICAL, EdtProblem.Level.of(SonarSeverity.BLOCKER));
        assertEquals(EdtProblem.Level.MAJOR, EdtProblem.Level.of(SonarSeverity.MAJOR));
        assertEquals(EdtProblem.Level.MINOR, EdtProblem.Level.of(SonarSeverity.MINOR));
        assertEquals(EdtProblem.Level.TRIVIAL, EdtProblem.Level.of(SonarSeverity.INFO));
    }

    @Test
    public void onlyProvenLinesAreTaken()
    {
        List<EdtProblem> problems = ProblemList.of(IssueSamples.file("a.bsl", TEXT,
            IssueSamples.issue("proven", SonarSeverity.MAJOR, IssuePlace.LINE, 2, null, null),
            IssueSamples.issue("beyond", SonarSeverity.MAJOR, IssuePlace.LINE, 99, null, null),
            reported("reported", 2, "", false),
            IssueSamples.issue("file", SonarSeverity.MAJOR, IssuePlace.FILE, 0, null, null),
            IssueSamples.issue("unknown", SonarSeverity.MAJOR, IssuePlace.UNKNOWN, 0, null, null)), TEXT);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).message().contains("proven"));
    }

    @Test
    public void aFittingHashAloneProvesNothing()
    {
        // Two equal statements: the reported one has moved, and its copy is now on the reported line.
        String text = "A = 1;\r\nB = 2;\r\nB = 2;\r\n";
        FileIssues issues =
            IssueSamples.file("a.bsl", text, reported("copy", 2, SourceText.of(text).hash(2), false));
        assertEquals(List.of(), ProblemList.of(issues, text));
        assertFalse(ProblemList.needsText(issues));
    }

    @Test
    public void withoutTheTextOfTheIssuesNothingIsProven()
    {
        FileIssues issues = IssueSamples.file("a.bsl", null,
            IssueSamples.issue("k", SonarSeverity.MAJOR, IssuePlace.LINE, 2, null, null));
        assertEquals(List.of(), ProblemList.of(issues, TEXT));
        assertFalse(ProblemList.needsText(issues));
    }

    @Test
    public void issuesOfAnotherTextAreLeftOut()
    {
        assertEquals(List.of(), ProblemList.of(
            IssueSamples.file("a.bsl", TEXT, IssueSamples.live("k", 1, TEXT)), "// new\r\n" + TEXT));
        assertEquals("other delimiters are the same text", 1, ProblemList.of(IssueSamples.file("a.bsl", TEXT,
            IssueSamples.live("k", 1, TEXT)), TEXT.replace("\r\n", "\n")).size());
    }

    @Test
    public void aLongMessageIsCut()
    {
        String key = "k".repeat(40_000);
        String message = ProblemList.of(IssueSamples.file("a.bsl", TEXT, IssueSamples.live(key, 1, TEXT)), TEXT)
            .get(0).message();
        assertEquals(ProblemList.MAX_MESSAGE, message.length());
        assertTrue(message.endsWith("..."));
    }

    @Test
    public void equalProblemsAreShownOnce()
    {
        MergedIssue issue = IssueSamples.live("k", 1, TEXT);
        assertEquals(1, ProblemList.of(IssueSamples.file("a.bsl", TEXT, issue, issue), TEXT).size());
    }
}
