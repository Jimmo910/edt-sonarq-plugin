/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.ConnectException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.osgi.util.NLS;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.core.localanalysis.BslUpdateChannel;
import ru.jimmo.edt.sonarq.core.localanalysis.LocalIssueProvider;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.IssueQuery;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.provider.IIssueProvider;
import ru.jimmo.edt.sonarq.core.provider.ServerIssueProvider;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link RefreshIssuesJob}. */
public class RefreshIssuesJobTest
{
    private static final class FakeProvider implements IIssueProvider
    {
        List<BranchInfo> branches = List.of();
        boolean branchesCapable;
        SonarServerException failure;
        RuntimeException runtimeFailure;
        IssueQuery lastQuery;

        @Override
        public IssueSnapshot fetchIssues(IssueQuery query, IProgressMonitor monitor) throws SonarServerException
        {
            if (runtimeFailure != null)
            {
                throw runtimeFailure;
            }
            if (failure != null)
            {
                throw failure;
            }
            lastQuery = query;
            return new IssueSnapshot(query, List.of(), 0, Instant.now());
        }

        @Override
        public List<BranchInfo> listBranches(String projectKey)
        {
            return branches;
        }

        @Override
        public boolean branchAnalysisSupported()
        {
            return branchesCapable;
        }
    }

    private IProject project;

    @Before
    public void setUp() throws CoreException
    {
        project = ResourcesPlugin.getWorkspace().getRoot().getProject("refresh-test");
        if (!project.exists())
        {
            project.create(new NullProgressMonitor());
        }
        project.open(new NullProgressMonitor());
    }

    @After
    public void tearDown() throws CoreException
    {
        project.delete(true, true, new NullProgressMonitor());
    }

    private RefreshResult run(FakeProvider provider, ProjectBinding binding, String sessionBranch)
        throws InterruptedException
    {
        AtomicReference<RefreshResult> result = new AtomicReference<>();
        RefreshIssuesJob job = new RefreshIssuesJob(provider, project, binding, sessionBranch, result::set);
        job.schedule();
        job.join();
        return result.get();
    }

    @Test
    public void queriesMainBranchWhenLocalBranchUnknown() throws Exception
    {
        FakeProvider provider = new FakeProvider();
        provider.branchesCapable = true;
        provider.branches = List.of(new BranchInfo("main", true));
        RefreshResult result = run(provider, new ProjectBinding("p", "", ""), null);
        assertFalse(result.isError());
        assertEquals("main", result.branchState().effectiveBranch());
        assertEquals("main", provider.lastQuery.branch());
    }

    @Test
    public void branchOverrideFromBindingIsUsed() throws Exception
    {
        FakeProvider provider = new FakeProvider();
        provider.branchesCapable = true;
        provider.branches = List.of(new BranchInfo("main", true), new BranchInfo("release/1", false));
        RefreshResult result = run(provider, new ProjectBinding("p", "release/1", ""), null);
        assertEquals("release/1", result.branchState().effectiveBranch());
        assertFalse(result.branchState().missingOnServer());
    }

    @Test
    public void sessionBranchWinsOverBinding() throws Exception
    {
        FakeProvider provider = new FakeProvider();
        provider.branchesCapable = true;
        provider.branches = List.of(new BranchInfo("main", true), new BranchInfo("release/1", false));
        RefreshResult result = run(provider, new ProjectBinding("p", "release/1", ""), "main");
        assertEquals("main", result.branchState().effectiveBranch());
    }

    @Test
    public void serverErrorIsReportedNotThrown() throws Exception
    {
        FakeProvider provider = new FakeProvider();
        provider.failure = new SonarServerException(500, "boom");
        RefreshResult result = run(provider, new ProjectBinding("p", "", ""), null);
        assertTrue(result.isError());
        assertEquals(NLS.bind(Messages.ServerFailure_ServerError, "500") + System.lineSeparator() + "boom",
            result.errorMessage());
    }

    @Test
    public void unexpectedRuntimeErrorIsReportedNotThrown() throws Exception
    {
        FakeProvider provider = new FakeProvider();
        provider.runtimeFailure = new IllegalStateException("kaboom");
        RefreshResult result = run(provider, new ProjectBinding("p", "", ""), null);
        assertTrue(result.isError());
        assertTrue(result.errorMessage().contains("kaboom"));
    }

    /**
     * Regression test for review minor M9: the raw {@code String.valueOf(exception)} - a Java class name and
     * its message - used to become the view's status line, which tells the user nothing they can act on. The
     * headline (the message's first line, see {@code SonarIssuesView#headlineOf}) must now be the localized
     * sentence, with the technical text kept on the following line for the tooltip and the Details dialog.
     */
    @Test
    public void unexpectedRuntimeErrorHeadlineIsLocalizedNotAJavaClassName()
    {
        String message = RefreshIssuesJob.toUserMessage(new IllegalStateException("kaboom"));
        String headline = message.lines().findFirst().orElse("");

        assertEquals(Messages.IssuesView_Status_UnexpectedError, headline);
        assertFalse("the headline must not be the exception's class name", headline.contains("IllegalState"));
        assertTrue("the technical detail must be kept for the log and the Details dialog",
            message.contains("java.lang.IllegalStateException: kaboom"));
    }

    @Test
    public void communityServerQueriesWithoutBranch() throws Exception
    {
        FakeProvider provider = new FakeProvider();
        provider.branchesCapable = false;
        provider.branches = List.of(new BranchInfo("main", true));
        RefreshResult result = run(provider, new ProjectBinding("p", "", ""), null);
        assertFalse(result.isError());
        assertNull(provider.lastQuery.branch());
        assertFalse(result.branchState().branchesSupported());
    }

    @Test
    public void authFailureProducesTokenHint() throws Exception
    {
        FakeProvider provider = new FakeProvider();
        provider.failure = new SonarServerException(401, "HTTP 401");
        RefreshResult result = run(provider, new ProjectBinding("p", "", ""), null);
        assertTrue(result.isError());
        assertEquals(NLS.bind(Messages.IssuesView_Status_AuthError, "401"),
            SonarIssuesView.headlineOf(result.errorMessage()));
    }

    /** Regression test: a transport failure without a message was taken for a success. */
    @Test
    public void failureWithoutAMessageIsReportedAsAnError() throws Exception
    {
        FakeProvider provider = new FakeProvider();
        provider.failure = new SonarServerException((String)null, new ConnectException());
        RefreshResult result = run(provider, new ProjectBinding("p", "", ""), null);
        assertTrue(result.isError());
        assertFalse(result.errorMessage().isBlank());
    }

    /** Cancelling the job must reach a request that is already waiting for the server. */
    @Test(timeout = 60_000)
    public void cancellingTheJobAbortsAStalledRequest() throws Exception
    {
        try (StubSonarServer server = new StubSonarServer();
            SonarHttpClient client = new SonarHttpClient(SonarConnection.of(server.url(), "t", 50)))
        {
            server.stall("/api/navigation/global");
            AtomicReference<RefreshResult> result = new AtomicReference<>();
            RefreshIssuesJob job = new RefreshIssuesJob(new ServerIssueProvider(client), project,
                new ProjectBinding("p", "", ""), null, result::set);
            job.schedule();
            assertTrue(server.awaitStalled());
            job.cancel();
            assertTrue("the job must stop long before the timeout",
                job.join(5_000, new NullProgressMonitor()));
            assertEquals(IStatus.CANCEL, job.getResult().getSeverity());
            assertNull(result.get());
        }
    }

    /**
     * Regression test for issue #4 point 2: local analysis (a BSL Language Server run) was reported under
     * the server-mode "Loading SonarQube issues" job title, which is wrong - local mode analyzes, it does
     * not download anything from a server.
     */
    @Test
    public void jobNameIsServerNameForNonLocalProvider()
    {
        assertEquals(Messages.RefreshJob_Name, RefreshIssuesJob.jobName(new FakeProvider()));
    }

    @Test
    public void jobNameIsLocalNameForLocalIssueProvider()
    {
        assertEquals(Messages.RefreshJob_LocalName, RefreshIssuesJob.jobName(localProvider()));
    }

    @Test
    public void isLocalProviderDistinguishesLocalFromServerProviders()
    {
        assertFalse(RefreshIssuesJob.isLocalProvider(new FakeProvider()));
        assertTrue(RefreshIssuesJob.isLocalProvider(localProvider()));
    }

    /**
     * The Progress view popup ({@code Job#setUser}) must stay scoped to local analysis: the fast
     * server-mode refresh is also run unattended by {@code AutoSyncScheduler} and must never surface a
     * foreground progress dialog (unattended-safety, see CLAUDE.md).
     */
    @Test
    public void onlyLocalAnalysisJobIsMarkedUserForForegroundProgress() throws CoreException
    {
        RefreshIssuesJob serverJob =
            new RefreshIssuesJob(new FakeProvider(), project, new ProjectBinding("p", "", ""), null, result ->
            {
            });
        RefreshIssuesJob localJob =
            new RefreshIssuesJob(localProvider(), project, new ProjectBinding("p", "", ""), null, result ->
            {
            });

        assertFalse(serverJob.isUser());
        assertTrue(localJob.isUser());
    }

    private static LocalIssueProvider localProvider()
    {
        return new LocalIssueProvider("k", Path.of("."), Path.of("."), null, null, "", 4, BslUpdateChannel.STABLE,
            (executable, srcDir, outputDir, configPath, monitor) -> outputDir);
    }
}
