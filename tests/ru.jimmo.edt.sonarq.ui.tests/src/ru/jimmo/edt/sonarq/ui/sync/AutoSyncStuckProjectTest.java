/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.service.prefs.BackingStoreException;

import ru.jimmo.edt.sonarq.core.client.SonarHttpClients;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;

/** Verifies that one stuck project does not keep a background cycle from finishing. */
public class AutoSyncStuckProjectTest
{
    private static final long TEST_TIMEOUT_MILLIS = 120_000L;

    private static final long LATCH_SECONDS = 30L;

    private final List<IProject> projects = new ArrayList<>();

    private StubSonarServer server;

    @Before
    public void setUp() throws IOException, CoreException, BackingStoreException
    {
        server = new StubSonarServer();
        server.respond("/api/navigation/global", 200, "{\"edition\":\"community\"}");
        server.on("/api/issues/search", exchange ->
        {
            if (exchange.getRequestURI().getRawQuery().contains("stuck"))
            {
                server.stall(exchange);
                return;
            }
            StubSonarServer.answer(exchange, 200, "{\"paging\":{\"total\":0},\"issues\":[]}");
        });
        IEclipsePreferences node = InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);
        node.put(PreferenceConstants.PREF_SERVER_URL, server.url());
        node.putInt(PreferenceConstants.PREF_TIMEOUT_SECONDS, 2);
    }

    @After
    public void tearDown() throws CoreException
    {
        IEclipsePreferences node = InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);
        node.remove(PreferenceConstants.PREF_SERVER_URL);
        node.remove(PreferenceConstants.PREF_TIMEOUT_SECONDS);
        SonarHttpClients.closeAll();
        server.close();
        for (IProject project : projects)
        {
            project.delete(true, true, new NullProgressMonitor());
        }
    }

    private void createProject(String name, String key) throws CoreException, BackingStoreException
    {
        IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject(name);
        project.create(new NullProgressMonitor());
        projects.add(project);
        project.open(new NullProgressMonitor());
        new ProjectBindingStore().save(project, new ProjectBinding(key, "", ""));
    }

    private long searchesFor(String key)
    {
        return server.requests().stream().filter(uri -> uri.contains("componentKeys=" + key)).count();
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void theCycleGoesOnAfterAStuckProject() throws Exception
    {
        // On both sides of the healthy project, so the order the workspace lists them in does not matter.
        createProject("auto-sync-1", "stuck-1");
        createProject("auto-sync-2", "healthy");
        createProject("auto-sync-3", "stuck-2");

        AutoSyncScheduler.refreshAllProjects(new NullProgressMonitor());

        assertEquals(1, searchesFor("stuck-1"));
        assertEquals(1, searchesFor("healthy"));
        assertEquals(1, searchesFor("stuck-2"));
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void aJobThatOutlivesTheLimitIsCancelled() throws Exception
    {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch cancelled = new CountDownLatch(1);
        Job job = endlessJob(started, cancelled);
        job.schedule();
        // A job cancelled while it is still queued never runs, and so never reports the cancellation.
        assertTrue(started.await(LATCH_SECONDS, TimeUnit.SECONDS));
        assertFalse(AutoSyncScheduler.joinOrCancel(job, 200, new NullProgressMonitor()));
        assertTrue(cancelled.await(LATCH_SECONDS, TimeUnit.SECONDS));
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void cancellingTheCycleCancelsTheRunningRefresh() throws Exception
    {
        Job job = endlessJob(new CountDownLatch(1), new CountDownLatch(1));
        IProgressMonitor monitor = new NullProgressMonitor();
        monitor.setCanceled(true);
        job.schedule();
        assertThrows(OperationCanceledException.class,
            () -> AutoSyncScheduler.joinOrCancel(job, TEST_TIMEOUT_MILLIS, monitor));
        job.join();
        assertTrue(job.getState() == Job.NONE);
    }

    private static Job endlessJob(CountDownLatch started, CountDownLatch cancelled)
    {
        return Job.create("endless", monitor ->
        {
            started.countDown();
            while (!monitor.isCanceled())
            {
                Thread.onSpinWait();
            }
            cancelled.countDown();
        });
    }
}
