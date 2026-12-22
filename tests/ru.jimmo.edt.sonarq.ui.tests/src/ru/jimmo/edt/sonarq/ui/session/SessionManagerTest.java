/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.IResourceChangeListener;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.live.FakeServer;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;

/** Tests for {@link SessionManager} with a project of a real workspace and without a workbench. */
public class SessionManagerTest
{
    private static final String MORE = SessionKit.TEXT + "MARK(2);\n";

    private SessionKit kit;

    private IProject project;

    private IFile module;

    private SessionManager manager;

    private boolean suitable = true;

    @Before
    public void setUp() throws Exception
    {
        kit = new SessionKit();
        IWorkspace workspace = ResourcesPlugin.getWorkspace();
        project = workspace.getRoot().getProject("session-manager-test");
        IProjectDescription description = workspace.newProjectDescription(project.getName());
        description.setLocationURI(kit.repository.root().toUri());
        project.create(description, null);
        project.open(null);
        module = project.getFile(SessionKit.A);
        manager = new SessionManager(opened -> suitable, opened -> kit.host, kit.engines, kit.scheduler, null);
        manager.install();
    }

    @After
    public void tearDown() throws Exception
    {
        manager.close(Duration.ofMillis(1));
        kit.scheduler.run();
        project.delete(false, true, null);
        kit.close();
    }

    private void open()
    {
        manager.changed(module, SessionKit.TEXT, false);
        manager.activated(module);
        kit.scheduler.run();
    }

    private static Set<String> keys(IFile file)
    {
        Set<String> keys = new TreeSet<>();
        try
        {
            for (IMarker marker : file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO))
            {
                keys.add(marker.getAttribute(IssueMarkers.ATTR_ISSUE_KEY, ""));
            }
        }
        catch (CoreException e)
        {
            throw new AssertionError(e);
        }
        return keys;
    }

    @Test
    public void anOpenedModuleBeginsASessionThatWritesTheMarkers() throws Exception
    {
        assertTrue(manager.find(project).isEmpty());
        open();

        ProjectSession session = manager.find(project).orElseThrow();
        assertEquals(ListState.Kind.LOADED, session.state().list().kind());
        assertEquals(SessionKit.A, session.state().openFile());
        FakeServer.await("the markers", () -> keys(module).equals(Set.of("a2"))
            && keys(project.getFile(SessionKit.B)).equals(Set.of("b2")));
    }

    @Test
    public void aSavedFileIsNoticed() throws Exception
    {
        open();
        manager.closed(module);
        module.setContents(new ByteArrayInputStream(MORE.getBytes(StandardCharsets.UTF_8)), true, false, null);
        kit.scheduler.run();
        assertEquals(1, manager.find(project).orElseThrow().state().changes().modules());
        assertEquals(1, kit.engines.running());
    }

    @Test
    public void aClosedProjectEndsItsSession() throws Exception
    {
        open();
        manager.changed(module, MORE, true);
        kit.scheduler.run();
        assertEquals(1, kit.engines.running());

        project.close(null);
        kit.scheduler.run();
        assertTrue(manager.find(project).isEmpty());
        assertEquals(0, kit.engines.running());
        assertTrue("a closed project gets none", manager.show(project).isEmpty());
    }

    @Test
    public void projectsWithAStoredBindingGetTheirCachedIssues() throws Exception
    {
        manager.restore();
        assertTrue("this one has no binding", manager.find(project).isEmpty());
        new ProjectBindingStore().save(project, new ProjectBinding(FakeSonar.KEY, "", ""));
        manager.restore();
        kit.scheduler.run();
        assertTrue(manager.find(project).isPresent());
        assertTrue("the server is not asked", kit.sonar.http.requests().isEmpty());
        assertEquals(0, kit.engines.running());
    }

    @Test
    public void aBoundProjectOpenedLaterGetsASessionThatRefreshesItself() throws Exception
    {
        new ProjectBindingStore().save(project, new ProjectBinding(FakeSonar.KEY, "", ""));
        project.close(null);
        manager.restore();
        kit.scheduler.run();
        assertTrue(manager.find(project).isEmpty());

        kit.host.setRefresh(60_000);
        project.open(null);
        kit.scheduler.run();
        ProjectSession session = manager.find(project).orElseThrow();
        assertEquals(ListState.Kind.EMPTY, session.state().list().kind());
        assertTrue("nothing is asked at once", kit.sonar.http.requests().isEmpty());
        kit.scheduler.advance(60_000);
        assertEquals(ListState.Kind.LOADED, session.state().list().kind());
        FakeServer.await("the markers", () -> keys(module).equals(Set.of("a2")));
    }

    @Test
    public void aBoundProjectImportedLaterGetsASession() throws Exception
    {
        new ProjectBindingStore().save(project, new ProjectBinding(FakeSonar.KEY, "", ""));
        IProjectDescription description = project.getDescription();
        project.delete(false, true, null);
        manager.restore();
        kit.scheduler.run();
        project.create(description, null);
        project.open(null);
        kit.scheduler.run();
        assertTrue(manager.find(project).isPresent());
    }

    @Test
    public void aProjectThatIsBoundLaterGetsASession() throws Exception
    {
        manager.restore();
        project.touch(null);
        kit.scheduler.run();
        assertTrue("not bound", manager.find(project).isEmpty());
        new ProjectBindingStore().save(project, new ProjectBinding(FakeSonar.KEY, "", ""));
        kit.scheduler.run();
        assertTrue(manager.find(project).isPresent());
    }

    @Test
    public void duringTheStartNoSessionBegins() throws Exception
    {
        new ProjectBindingStore().save(project, new ProjectBinding(FakeSonar.KEY, "", ""));
        project.close(null);
        project.open(null);
        kit.scheduler.run();
        assertTrue(manager.find(project).isEmpty());
    }

    @Test
    public void aProjectOfAnotherKindGetsNoSession()
    {
        suitable = false;
        open();
        assertTrue(manager.find(project).isEmpty());
        assertTrue(manager.show(project).isEmpty());
    }

    @Test
    public void aBindingSetInTheProjectIsUsed() throws Exception
    {
        open();
        kit.host.binding = new ProjectBinding("another", "", "");
        new ProjectBindingStore().save(project, kit.host.binding);
        kit.scheduler.advance(1_000);
        assertEquals("another",
            manager.find(project).orElseThrow().state().binding().binding().projectKey());
    }

    @Test
    public void changedSettingsAreReadAgain() throws Exception
    {
        open();
        manager.changed(module, MORE, true);
        kit.scheduler.run();
        kit.host.setLive(false);
        manager.settingsChanged();
        kit.scheduler.advance(1_000);
        assertEquals(0, kit.engines.running());
    }

    @Test
    public void theEnginesOfAllSessionsAreStoppedForTheDeletion()
    {
        open();
        manager.changed(module, MORE, true);
        kit.scheduler.run();
        assertEquals(1, kit.engines.running());
        manager.stopDownloadedEngines();
        kit.scheduler.run();
        assertEquals(0, kit.engines.running());
    }

    @Test
    public void onlyProjectsThatMayHaveASessionAreOffered() throws Exception
    {
        assertTrue(manager.projects().contains(project));
        project.close(null);
        assertFalse(manager.projects().contains(project));
        project.open(null);
        suitable = false;
        assertEquals(List.of(), manager.projects());
    }

    @Test
    public void nothingBeginsAfterTheEnd()
    {
        open();
        manager.close(Duration.ofMillis(1));
        kit.scheduler.run();
        assertTrue(manager.show(project).isEmpty());
        manager.settingsChanged();
        assertEquals(0, kit.scheduler.timers());
    }

    @Test
    public void typingMakesTheSessionTheActiveOne()
    {
        manager.changed(module, SessionKit.TEXT, false);
        kit.scheduler.run();
        manager.changed(module, MORE, true);
        kit.scheduler.run();
        assertEquals("nobody told of an activation", 1, kit.engines.running());
        assertEquals(SessionKit.A, manager.find(project).orElseThrow().state().openFile());
    }

    @Test
    public void theEngineOfAProjectClosedJustBeforeTheEndIsEnded() throws Exception
    {
        open();
        manager.changed(module, MORE, true);
        kit.scheduler.run();
        assertEquals(1, kit.engines.running());

        // From here on no thread does anything for the sessions.
        project.close(null);
        assertFalse("the session has not ended", manager.close(Duration.ofMillis(1)));
        assertEquals(0, kit.engines.running());
    }

    @Test
    public void aSessionBegunWhileTheProjectIsBeingClosedEndsToo() throws Exception
    {
        open();
        IResourceChangeListener editor = event -> manager.changed(module, MORE, true);
        IWorkspace workspace = ResourcesPlugin.getWorkspace();
        workspace.addResourceChangeListener(editor, IResourceChangeEvent.PRE_CLOSE);
        try
        {
            project.close(null);
        }
        finally
        {
            workspace.removeResourceChangeListener(editor);
        }
        kit.scheduler.run();
        assertTrue(manager.find(project).isEmpty());
        assertEquals(0, kit.engines.running());
    }
}
