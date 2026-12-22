/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;
import ru.jimmo.edt.sonarq.core.suppress.LineAnchor;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.views.IssueEntry;

/** Tests for {@link IssueMarkerSynchronizer}. */
public class IssueMarkerSynchronizerTest
{
    private static final String RELATIVE_PATH = "src/Module.bsl";

    private IProject project;
    private IFile file;
    private IssueMarkerSynchronizer synchronizer;

    @Before
    public void setUp() throws CoreException
    {
        project = ResourcesPlugin.getWorkspace().getRoot().getProject("marker-sync-test");
        if (!project.exists())
        {
            project.create(new NullProgressMonitor());
        }
        project.open(new NullProgressMonitor());
        IFolder folder = project.getFolder("src");
        if (!folder.exists())
        {
            folder.create(true, true, new NullProgressMonitor());
        }
        file = project.getFile(RELATIVE_PATH);
        if (!file.exists())
        {
            file.create(new ByteArrayInputStream("test".getBytes(StandardCharsets.UTF_8)), true,
                new NullProgressMonitor());
        }
        synchronizer = new IssueMarkerSynchronizer();
    }

    @After
    public void tearDown() throws CoreException
    {
        project.delete(true, true, new NullProgressMonitor());
    }

    @Test
    public void createsMarkerWithAttributesAndSeverityMapping() throws CoreException
    {
        synchronizer.sync(project,
            List.of(new IssueEntry(issue("k1", "bsl:Rule1", SonarSeverity.BLOCKER, 10), RELATIVE_PATH)));

        IMarker marker = onlyMarker();
        assertEquals("SonarQube, " + Messages.IssueMarker_Blocker + ": boom [bsl:Rule1]",
            marker.getAttribute(IMarker.MESSAGE, ""));
        assertEquals(IMarker.SEVERITY_WARNING, marker.getAttribute(IMarker.SEVERITY, -1));
        assertEquals(10, marker.getAttribute(IMarker.LINE_NUMBER, -1));
        assertEquals("bsl:Rule1", marker.getAttribute(IssueMarkers.ATTR_RULE_KEY, ""));
        assertEquals("BLOCKER", marker.getAttribute(IssueMarkers.ATTR_SONAR_SEVERITY, ""));
        assertEquals("k1", marker.getAttribute(IssueMarkers.ATTR_ISSUE_KEY, ""));
    }

    /**
     * The anchor travels onto the marker verbatim, which is what lets the Problems-view quick fix verify the
     * line it is about to wrap when no issues view is open to hold the issue model.
     */
    @Test
    public void createsMarkerWithTheIssuesLineAnchor() throws CoreException
    {
        String anchor = LineAnchor.of("    А = 1;");

        synchronizer.sync(project, List.of(new IssueEntry(
            issue("k1a", "bsl:Rule1", SonarSeverity.MAJOR, 10).withAnchor(anchor), RELATIVE_PATH)));

        assertEquals(anchor, onlyMarker().getAttribute(IssueMarkers.ATTR_LINE_ANCHOR, ""));
    }

    @Test
    public void underlinesTheAnchoredTextOnly() throws CoreException
    {
        SonarIssue anchored = issue("k1b", "bsl:Rule1", SonarSeverity.MAJOR, 1).withAnchor(LineAnchor.of("test"));

        synchronizer.sync(project, List.of(new IssueEntry(
            anchored.withLocation(new TextRange(1, 1, 1, 3), null), RELATIVE_PATH)));
        assertEquals(1, onlyMarker().getAttribute(IMarker.CHAR_START, -1));
        assertEquals(3, onlyMarker().getAttribute(IMarker.CHAR_END, -1));

        synchronizer.sync(project, List.of(new IssueEntry(anchored.withAnchor(LineAnchor.of("other")),
            RELATIVE_PATH)));
        assertEquals("the saved text is another one", -1, onlyMarker().getAttribute(IMarker.CHAR_START, -1));
        assertEquals(1, onlyMarker().getAttribute(IMarker.LINE_NUMBER, -1));
    }

    @Test
    public void criticalMapsToWarning() throws CoreException
    {
        synchronizer.sync(project,
            List.of(new IssueEntry(issue("k2", "bsl:Rule2", SonarSeverity.CRITICAL, 1), RELATIVE_PATH)));
        assertEquals(IMarker.SEVERITY_WARNING, onlyMarker().getAttribute(IMarker.SEVERITY, -1));
    }

    @Test
    public void majorMapsToInfoAndIsNamedInTheMessage() throws CoreException
    {
        synchronizer.sync(project,
            List.of(new IssueEntry(issue("k3", "bsl:Rule3", SonarSeverity.MAJOR, 1), RELATIVE_PATH)));
        assertEquals(IMarker.SEVERITY_INFO, onlyMarker().getAttribute(IMarker.SEVERITY, -1));
    }

    @Test
    public void minorMapsToInfo() throws CoreException
    {
        synchronizer.sync(project,
            List.of(new IssueEntry(issue("k4", "bsl:Rule4", SonarSeverity.MINOR, 1), RELATIVE_PATH)));
        assertEquals(IMarker.SEVERITY_INFO, onlyMarker().getAttribute(IMarker.SEVERITY, -1));
    }

    @Test
    public void infoMapsToInfo() throws CoreException
    {
        synchronizer.sync(project,
            List.of(new IssueEntry(issue("k5", "bsl:Rule5", SonarSeverity.INFO, 1), RELATIVE_PATH)));
        assertEquals(IMarker.SEVERITY_INFO, onlyMarker().getAttribute(IMarker.SEVERITY, -1));
    }

    @Test
    public void zeroLineOmitsLineNumberAttribute() throws CoreException
    {
        synchronizer.sync(project,
            List.of(new IssueEntry(issue("k6", "bsl:Rule6", SonarSeverity.MINOR, 0), RELATIVE_PATH)));
        assertEquals(-1, onlyMarker().getAttribute(IMarker.LINE_NUMBER, -1));
    }

    @Test
    public void nullPathAndMissingFileEntriesAreSkipped() throws CoreException
    {
        IssueEntry unmapped = new IssueEntry(issue("k7", "bsl:Rule7", SonarSeverity.MAJOR, 1), null);
        IssueEntry missingFile = new IssueEntry(issue("k8", "bsl:Rule8", SonarSeverity.MAJOR, 1), "src/Missing.bsl");

        synchronizer.sync(project, List.of(unmapped, missingFile));

        assertEquals(0, file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO).length);
        assertEquals(0, project.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_INFINITE).length);
    }

    @Test
    public void syncCountsCreatedAndMissingFileSeparatelyFromUnmappedEntries() throws CoreException
    {
        IssueEntry existing = new IssueEntry(issue("k12", "bsl:Rule12", SonarSeverity.MAJOR, 1), RELATIVE_PATH);
        IssueEntry missingFile = new IssueEntry(issue("k13", "bsl:Rule13", SonarSeverity.MAJOR, 1), "src/Missing.bsl");
        IssueEntry unmapped = new IssueEntry(issue("k14", "bsl:Rule14", SonarSeverity.MAJOR, 1), null);

        MarkerSyncResult result = synchronizer.sync(project, List.of(existing, missingFile, unmapped));

        assertEquals(1, result.created());
        assertEquals(1, result.missingFile());
    }

    @Test
    public void syncRefreshesResourceTreeSoFileWrittenDirectlyToDiskIsFound() throws CoreException, IOException
    {
        String newRelativePath = "src/WrittenDirectlyToDisk.bsl";
        IFile newFile = project.getFile(newRelativePath);
        Files.write(newFile.getLocation().toFile().toPath(), "test".getBytes(StandardCharsets.UTF_8));
        // Sanity check: the workspace resource tree does not know about the file yet, because it was
        // written straight to disk instead of through the IFile API.
        assertFalse(newFile.exists());

        MarkerSyncResult result = synchronizer.sync(project,
            List.of(new IssueEntry(issue("k15", "bsl:Rule15", SonarSeverity.MAJOR, 1), newRelativePath)));

        assertEquals(1, result.created());
        assertEquals(0, result.missingFile());
    }

    @Test
    public void syncRefreshesAWholeMissingFolderChainSoADeeplyWrittenFileIsFound()
        throws CoreException, IOException
    {
        // Not just the file: the folders leading to it are unknown to the workspace too (a git checkout
        // outside EDT looks like this), and a resource can only be created once its parent is in the tree.
        String newRelativePath = "src/Fresh/Deep/Module.bsl";
        IFile newFile = project.getFile(newRelativePath);
        Path onDisk = newFile.getLocation().toFile().toPath();
        Files.createDirectories(onDisk.getParent());
        Files.write(onDisk, "test".getBytes(StandardCharsets.UTF_8));
        assertFalse(project.getFolder("src/Fresh").exists());
        assertFalse(newFile.exists());

        MarkerSyncResult result = synchronizer.sync(project,
            List.of(new IssueEntry(issue("k16", "bsl:Rule16", SonarSeverity.MAJOR, 3), newRelativePath)));

        assertEquals(1, result.created());
        assertEquals(0, result.missingFile());
        assertEquals(1, newFile.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO).length);
    }

    @Test
    public void syncOfPresentFilesDoesNotRefreshTheRestOfTheProject() throws CoreException, IOException
    {
        // A file written straight to disk that no entry refers to: the full-depth project refresh this
        // sync used to run unconditionally would have pulled it into the resource tree as a side effect.
        // Nothing else in a sync touches the tree, so its continued absence is exactly "no full-depth
        // refresh happened".
        IFile unrelated = project.getFile("src/Unrelated.bsl");
        Files.write(unrelated.getLocation().toFile().toPath(), "test".getBytes(StandardCharsets.UTF_8));
        assertFalse(unrelated.exists());

        MarkerSyncResult result = synchronizer.sync(project,
            List.of(new IssueEntry(issue("k17", "bsl:Rule17", SonarSeverity.MAJOR, 1), RELATIVE_PATH)));

        assertEquals(1, result.created());
        assertFalse("only the files the sync is about to mark may be refreshed", unrelated.exists());
    }

    @Test
    public void repeatedSyncDoesNotDuplicateMarkers() throws CoreException
    {
        List<IssueEntry> entries =
            List.of(new IssueEntry(issue("k9", "bsl:Rule9", SonarSeverity.MAJOR, 5), RELATIVE_PATH));

        synchronizer.sync(project, entries);
        synchronizer.sync(project, entries);

        assertEquals(1, file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO).length);
    }

    @Test
    public void syncWithEmptyListClearsExistingMarkers() throws CoreException
    {
        synchronizer.sync(project,
            List.of(new IssueEntry(issue("k10", "bsl:Rule10", SonarSeverity.MAJOR, 1), RELATIVE_PATH)));

        synchronizer.sync(project, List.of());

        assertEquals(0, file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO).length);
    }

    @Test
    public void clearAllRemovesMarkers() throws CoreException
    {
        synchronizer.sync(project,
            List.of(new IssueEntry(issue("k11", "bsl:Rule11", SonarSeverity.MAJOR, 1), RELATIVE_PATH)));

        synchronizer.clearAll();

        assertEquals(0, file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO).length);
    }

    private IMarker onlyMarker() throws CoreException
    {
        IMarker[] markers = file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO);
        assertEquals(1, markers.length);
        return markers[0];
    }

    private static SonarIssue issue(String key, String ruleKey, SonarSeverity severity, int line)
    {
        return new SonarIssue(key, ruleKey, severity, SonarIssueType.CODE_SMELL, "proj:" + RELATIVE_PATH, "boom",
            line);
    }
}
