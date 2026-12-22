/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.suppress;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jface.text.Document;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.suppress.LineAnchor;
import ru.jimmo.edt.sonarq.core.suppress.SuppressionOutcome;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;
import ru.jimmo.edt.sonarq.ui.markers.IssueSamples;

/** Tests for {@link IssueSuppression} and {@link SuppressionOffsets}. */
public class IssueSuppressionTest
{
    private static final String TEXT = "А = 1;\r\n\tБ = 2;\r\nВ = 3;\r\n";

    private static final String SUPPRESSED =
        "А = 1;\r\n\t// BSLLS:Rule-off\r\n\tБ = 2;\r\n\t// BSLLS:Rule-on\r\nВ = 3;\r\n";

    private IProject project;

    private IFile file;

    @Before
    public void setUp() throws CoreException
    {
        project = ResourcesPlugin.getWorkspace().getRoot().getProject("issue-suppression-test");
        project.create(new NullProgressMonitor());
        project.open(new NullProgressMonitor());
        project.setDefaultCharset("UTF-8", new NullProgressMonitor());
        file = project.getFile("a.bsl");
        file.create(new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8)), true,
            new NullProgressMonitor());
    }

    @After
    public void tearDown() throws CoreException
    {
        project.delete(true, true, new NullProgressMonitor());
    }

    @Test
    public void aVerifiedIssueIsSuppressedAndTheMarkersFollowTheirText() throws Exception
    {
        IMarker suppressed = marker("k", 2, "Б = 2;");
        IMarker sameLine = marker("same", 2, "2");
        IMarker below = marker("below", 3, "В = 3;");

        assertEquals(2, IssueSuppression.apply(file, IssueSamples.live("k", 2, TEXT), 2).line());

        String after = new String(file.getContents(true).readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(SUPPRESSED, after);
        assertEquals(false, suppressed.exists());
        assertEquals("2", textOf(sameLine, after));
        assertEquals(3, sameLine.getAttribute(IMarker.LINE_NUMBER, -1));
        assertEquals("В = 3;", textOf(below, after));
        assertEquals(5, below.getAttribute(IMarker.LINE_NUMBER, -1));
    }

    @Test
    public void aReportedLineIsNeverUsed() throws Exception
    {
        MergedIssue reported = IssueSamples.issue("k", SonarSeverity.MAJOR, IssuePlace.REPORTED, 2, null,
            LineAnchor.of(new Document(TEXT), 2));

        assertEquals(SuppressionOutcome.ANCHOR_MISSING, IssueSuppression.apply(file, reported, 2).outcome());
        assertEquals(TEXT, new String(file.getContents(true).readAllBytes(), StandardCharsets.UTF_8));
    }

    @Test
    public void offsetsOfTheWrappedTextAndBehindItMove()
    {
        SuppressionOffsets offsets = SuppressionOffsets.of(new Document(SUPPRESSED), 2, "bsl:Rule");

        assertEquals("above", 3, offsets.shift(3));
        int wrapped = offsets.shift(TEXT.indexOf("Б"));
        assertEquals(SUPPRESSED.indexOf("Б"), wrapped);
        assertEquals(SUPPRESSED.indexOf("В = 3"), offsets.shift(TEXT.indexOf("В = 3")));
        int start = TEXT.indexOf("Б");
        assertEquals("an end at the line end stays in the line", wrapped + 8,
            offsets.shiftEnd(start, TEXT.indexOf("В = 3")));
    }

    @Test
    public void offsetsAreUnknownWithoutTheComment()
    {
        assertNull(SuppressionOffsets.of(new Document(TEXT), 2, "Rule"));
        assertNull(SuppressionOffsets.of(new Document(""), 7, "Rule"));
    }

    private IMarker marker(String key, int line, String text) throws CoreException
    {
        IMarker marker = file.createMarker(IssueMarkers.MARKER_TYPE);
        marker.setAttribute(IssueMarkers.ATTR_ISSUE_KEY, key);
        marker.setAttribute(IssueMarkers.ATTR_RULE_KEY, "bsl:Rule");
        marker.setAttribute(IMarker.LINE_NUMBER, line);
        int start = TEXT.indexOf(text);
        marker.setAttribute(IMarker.CHAR_START, start);
        marker.setAttribute(IMarker.CHAR_END, start + text.length());
        return marker;
    }

    private static String textOf(IMarker marker, String text)
    {
        return text.substring(marker.getAttribute(IMarker.CHAR_START, -1), marker.getAttribute(IMarker.CHAR_END, -1));
    }
}
