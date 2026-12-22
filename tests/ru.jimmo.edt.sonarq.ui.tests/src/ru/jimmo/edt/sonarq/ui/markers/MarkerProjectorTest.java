/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IMarkerDelta;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.IResourceChangeListener;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link MarkerProjector}. */
public class MarkerProjectorTest
{
    private static final String TEXT = "А = 1;\r\n\tБ = 2;\r\nВ = 3;\r\n";

    private final AtomicBoolean enabled = new AtomicBoolean(true);

    /** The marker changes of every resource change event that had some. */
    private final List<List<IMarkerDelta>> events = new CopyOnWriteArrayList<>();

    private final IResourceChangeListener recorder = event ->
    {
        IMarkerDelta[] deltas = event.findMarkerDeltas(IssueMarkers.MARKER_TYPE, true);
        if (deltas.length > 0)
        {
            events.add(List.of(deltas));
        }
    };

    private IProject project;

    private MarkerProjector projector;

    @Before
    public void setUp() throws CoreException
    {
        project = ResourcesPlugin.getWorkspace().getRoot().getProject("marker-projector-test");
        project.create(new NullProgressMonitor());
        project.open(new NullProgressMonitor());
        project.setDefaultCharset("UTF-8", new NullProgressMonitor());
        ResourcesPlugin.getWorkspace().addResourceChangeListener(recorder, IResourceChangeEvent.POST_CHANGE);
        projector = new MarkerProjector(project, enabled::get, 50);
    }

    @After
    public void tearDown() throws CoreException
    {
        projector.dispose();
        ResourcesPlugin.getWorkspace().removeResourceChangeListener(recorder);
        project.delete(true, true, new NullProgressMonitor());
    }

    @Test
    public void writesExactRangesAndPlaces() throws Exception
    {
        IFile file = create("a.bsl", TEXT);
        MergedIssue exact = IssueSamples.issue("exact", SonarSeverity.CRITICAL, IssuePlace.LINE, 2,
            new TextRange(2, 1, 2, 2), "anchor");
        MergedIssue reported = IssueSamples.issue("reported", SonarSeverity.MINOR, IssuePlace.REPORTED, 3, null,
            "anchor");
        MergedIssue whole = IssueSamples.issue("whole", SonarSeverity.MAJOR, IssuePlace.FILE, 0, null, null);
        MergedIssue unknown = IssueSamples.issue("unknown", SonarSeverity.MAJOR, IssuePlace.UNKNOWN, 0, null, null);

        project(IssueSamples.file("a.bsl", TEXT, exact, reported, whole, unknown));

        assertEquals(Set.of("exact", "reported", "whole"), keys(file));
        IMarker marker = marker(file, "exact");
        assertEquals("Б", TEXT.substring(marker.getAttribute(IMarker.CHAR_START, -1),
            marker.getAttribute(IMarker.CHAR_END, -1)));
        assertEquals(IMarker.SEVERITY_WARNING, marker.getAttribute(IMarker.SEVERITY, -1));
        assertEquals("SonarQube, " + Messages.IssueMarker_Critical + ": message of exact [bsl:Rule]", marker.getAttribute(IMarker.MESSAGE, ""));
        assertEquals("anchor", marker.getAttribute(IssueMarkers.ATTR_LINE_ANCHOR, ""));
        assertEquals("a reported line is not proven", "",
            marker(file, "reported").getAttribute(IssueMarkers.ATTR_LINE_ANCHOR, "?"));
        assertFalse(marker(file, "whole").getAttributes().containsKey(IMarker.LINE_NUMBER));
        assertFalse(marker(file, "whole").getAttributes().containsKey(IMarker.CHAR_START));
    }

    @Test
    public void changesMarkersInsteadOfRecreatingThem() throws Exception
    {
        IFile file = create("a.bsl", TEXT);
        IFile other = create("b.bsl", TEXT);
        FileIssues untouched = IssueSamples.file("b.bsl", TEXT, IssueSamples.live("z", 1, TEXT));
        project(IssueSamples.file("a.bsl", TEXT, IssueSamples.live("same", 1, TEXT),
            IssueSamples.live("moved", 2, TEXT), IssueSamples.live("gone", 3, TEXT)), untouched);
        long same = marker(file, "same").getId();
        long moved = marker(file, "moved").getId();
        long foreign = marker(other, "z").getId();
        events.clear();

        projector.issuesChanged(IssueSamples.snapshot(IssueSamples.file("a.bsl", TEXT,
            IssueSamples.live("same", 1, TEXT), IssueSamples.live("moved", 3, TEXT)), untouched),
            Set.of("a.bsl", "b.bsl"));
        await();

        assertEquals(same, marker(file, "same").getId());
        assertEquals(moved, marker(file, "moved").getId());
        assertEquals(3, marker(file, "moved").getAttribute(IMarker.LINE_NUMBER, -1));
        assertEquals(foreign, marker(other, "z").getId());
        assertEquals(1, events.size());
        assertEquals("only the moved and the removed marker change", 2, events.get(0).size());
    }

    @Test
    public void unchangedFilesAreReportedAsWrittenWithoutAnEvent() throws Exception
    {
        create("a.bsl", TEXT);
        FileIssues issues = IssueSamples.file("a.bsl", TEXT, IssueSamples.live("a", 1, TEXT));
        project(issues);
        events.clear();
        List<Set<String>> written = new CopyOnWriteArrayList<>();
        projector.addListener(written::add);

        projector.refresh();
        await();

        assertTrue(events.isEmpty());
        assertEquals(List.of(Set.of("a.bsl")), written);
        assertTrue(projector.isWritten("a.bsl", issues));
        assertFalse(projector.isWritten("a.bsl", null));
    }

    @Test
    public void severalChangesAreWrittenAtOnce() throws Exception
    {
        IFile file = create("a.bsl", TEXT);

        for (int line = 1; line <= 3; line++)
        {
            projector.issuesChanged(IssueSamples.snapshot(IssueSamples.file("a.bsl", TEXT,
                IssueSamples.live("k", line, TEXT))), Set.of("a.bsl"));
        }
        await();

        assertEquals(3, marker(file, "k").getAttribute(IMarker.LINE_NUMBER, -1));
        assertEquals(1, events.size());
    }

    @Test
    public void manyIssuesAreWrittenInBatches() throws Exception
    {
        int perFile = MarkerProjector.BATCH_SIZE / 2;
        List<FileIssues> files = new ArrayList<>();
        for (int index = 0; index < 8; index++)
        {
            create(index + ".bsl", TEXT);
            MergedIssue[] issues = new MergedIssue[perFile];
            Arrays.setAll(issues, number -> IssueSamples.live("k" + number, 1 + number % 3, TEXT));
            files.add(IssueSamples.file(index + ".bsl", TEXT, issues));
        }

        project(files.toArray(FileIssues[]::new));

        assertEquals(8 * perFile,
            project.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_INFINITE).length);
        assertEquals("two files each", 4, events.size());
    }

    @Test
    public void issuesOfUnsavedTextWaitForTheSave() throws Exception
    {
        IFile file = create("a.bsl", TEXT);
        project(IssueSamples.file("a.bsl", TEXT, IssueSamples.live("old", 1, TEXT)));
        String edited = "Новая = 0;\r\n" + TEXT;
        FileIssues issues = IssueSamples.file("a.bsl", edited, IssueSamples.live("new", 1, edited));

        projector.issuesChanged(IssueSamples.snapshot(issues), Set.of("a.bsl"));
        await();
        assertEquals(Set.of("old"), keys(file));
        assertFalse(projector.isWritten("a.bsl", issues));

        file.setContents(bytes(edited), true, false, null);
        await();
        assertEquals(Set.of("new"), keys(file));
        assertTrue(projector.isWritten("a.bsl", issues));
    }

    @Test
    public void thePreferenceRemovesAndRestoresTheMarkers() throws Exception
    {
        IFile file = create("a.bsl", TEXT);
        FileIssues issues = IssueSamples.file("a.bsl", TEXT, IssueSamples.live("a", 1, TEXT));
        project(issues);

        enabled.set(false);
        projector.refresh();
        await();
        assertTrue(keys(file).isEmpty());
        assertFalse(projector.isWritten("a.bsl", issues));

        enabled.set(true);
        projector.refresh();
        await();
        assertEquals(Set.of("a"), keys(file));
    }

    @Test
    public void markersNobodyKnowsAreRemovedAtTheFirstSnapshot() throws Exception
    {
        IFile file = create("a.bsl", TEXT);
        file.createMarker(IssueMarkers.MARKER_TYPE).setAttribute(IssueMarkers.ATTR_ISSUE_KEY, "left over");

        project();

        assertTrue(keys(file).isEmpty());
    }

    private void project(FileIssues... files) throws InterruptedException
    {
        Set<String> paths = new HashSet<>();
        for (FileIssues file : files)
        {
            paths.add(file.path());
        }
        projector.issuesChanged(IssueSamples.snapshot(files), paths);
        await();
    }

    private void await() throws InterruptedException
    {
        projector.job().join();
    }

    private IFile create(String name, String text) throws CoreException
    {
        IFile file = project.getFile(name);
        file.create(bytes(text), true, new NullProgressMonitor());
        return file;
    }

    private static ByteArrayInputStream bytes(String text)
    {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static Set<String> keys(IFile file) throws CoreException
    {
        Set<String> keys = new HashSet<>();
        for (IMarker marker : file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO))
        {
            keys.add(marker.getAttribute(IssueMarkers.ATTR_ISSUE_KEY, ""));
        }
        return keys;
    }

    private static IMarker marker(IFile file, String key) throws CoreException
    {
        for (IMarker marker : file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO))
        {
            if (key.equals(marker.getAttribute(IssueMarkers.ATTR_ISSUE_KEY, "")))
            {
                return marker;
            }
        }
        throw new AssertionError("no marker " + key);
    }
}
