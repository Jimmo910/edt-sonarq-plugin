/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILogListener;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.Status;
import org.eclipse.osgi.util.NLS;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchConfig;
import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchMode;
import ru.jimmo.edt.sonarq.core.analysis.ICiTrigger;
import ru.jimmo.edt.sonarq.core.analysis.ScannerLaunch;
import ru.jimmo.edt.sonarq.core.client.ISonarServerClient;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.CeTask;
import ru.jimmo.edt.sonarq.core.net.Network;
import ru.jimmo.edt.sonarq.core.net.ProxyRoute;
import ru.jimmo.edt.sonarq.core.net.TestCertificates;
import ru.jimmo.edt.sonarq.core.provider.AnalysisTarget;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;

/**
 * Tests for {@link AnalysisJob}.
 *
 * <p>Everything the job does around the scanner is covered here: the CI trigger dispatch (and the transport
 * lifetime of review minor M2), the pre-flight checks that decide whether a scanner is launched at all, the
 * {@code report-task.txt} to Compute-Engine polling handover with its terminal outcomes, cancellation and
 * timeout, the source-root resolution, and the way failures reach the status line. Nothing here starts a
 * process or opens a socket: the step that starts the scanner is replaced by one that records it, the server
 * is a fake client, and the CI transport is a fake trigger. The polling budget is injected so the timeout
 * path costs milliseconds instead of ten minutes.
 */
public class AnalysisJobTest
{
    private static final String CI_URL = "https://gitlab.example.com/api/v4/projects/1/trigger/pipeline";
    private static final String CI_QUERY = "?token=glptt-1&ref={branch}";
    private static final String TASK_ID = "AXf3n2";
    private static final AnalysisJob.PollingBudget FAST_POLLING = new AnalysisJob.PollingBudget(2000L, 5L);

    /** A server client that answers from fields; every unused operation fails loudly. */
    private static final class FakeClient implements ISonarServerClient
    {
        private Set<String> languages = Set.of("bsl");
        private SonarServerException languagesFailure;
        private RuntimeException languagesRuntimeFailure;
        private final Deque<CeTask> tasks = new ArrayDeque<>();
        private CeTask repeatedTask = new CeTask("IN_PROGRESS", "");
        private SonarServerException ceFailure;
        private final List<String> polledTaskIds = new ArrayList<>();
        private String edition = "developer";
        private SonarServerException editionFailure;
        private List<BranchInfo> branches =
            List.of(new BranchInfo("main", true), new BranchInfo("develop", false));
        private List<BranchInfo> branchesFromTheSecondCall;
        private SonarServerException branchesFailure;
        private RuntimeException branchesRuntimeFailure;
        private final List<String> listedProjects = new ArrayList<>();

        @Override
        public Set<String> serverLanguages() throws SonarServerException
        {
            if (languagesRuntimeFailure != null)
            {
                throw languagesRuntimeFailure;
            }
            if (languagesFailure != null)
            {
                throw languagesFailure;
            }
            return languages;
        }

        @Override
        public CeTask ceTaskStatus(String taskId) throws SonarServerException
        {
            polledTaskIds.add(taskId);
            if (ceFailure != null)
            {
                throw ceFailure;
            }
            return tasks.isEmpty() ? repeatedTask : tasks.poll();
        }

        @Override
        public String serverVersion()
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public String serverEdition() throws SonarServerException
        {
            if (editionFailure != null)
            {
                throw editionFailure;
            }
            return edition;
        }

        @Override
        public boolean hasBranchPlugin(String projectKey)
        {
            return false;
        }

        @Override
        public List<BranchInfo> listBranches(String projectKey) throws SonarServerException
        {
            listedProjects.add(projectKey);
            if (branchesRuntimeFailure != null)
            {
                throw branchesRuntimeFailure;
            }
            if (branchesFailure != null)
            {
                throw branchesFailure;
            }
            return branchesFromTheSecondCall != null && listedProjects.size() > 1 ? branchesFromTheSecondCall
                : branches;
        }
    }

    /** A CI transport that records what it was asked to do, and whether it was released. */
    private static final class FakeTrigger implements ICiTrigger
    {
        private int status = 200;
        private IOException failure;
        private RuntimeException runtimeFailure;
        private boolean closed;
        private boolean triggered;
        private String urlTemplate;
        private String branch;
        private String secretHeader;

        @Override
        public int trigger(String template, String branchName, String secret) throws IOException
        {
            this.triggered = true;
            this.urlTemplate = template;
            this.branch = branchName;
            this.secretHeader = secret;
            if (runtimeFailure != null)
            {
                throw runtimeFailure;
            }
            if (failure != null)
            {
                throw failure;
            }
            return status;
        }

        @Override
        public void close()
        {
            closed = true;
        }
    }

    /** A job with a scripted git branch and a scanner that only records what it was asked to upload. */
    private class RecordingJob extends AnalysisJob
    {
        RecordingJob(AnalysisRequest request)
        {
            super(request, () -> unchanged, (target, cancelled) ->
            {
                questions.add(target);
                whileAsking.run();
                return agree;
            }, successes::incrementAndGet, statuses::add, timeout ->
            {
                requestedTimeouts.add(Integer.valueOf(timeout));
                whileConnecting.run();
                return trigger;
            }, FAST_POLLING);
        }

        @Override
        String localBranch()
        {
            return gitBranch;
        }

        @Override
        IStatus runProcessAndAwait(Path executable, AnalysisTarget target, IProgressMonitor monitor)
            throws IOException
        {
            uploads.add(target);
            commands.add(scannerLaunch(executable, target, stateLocation).command());
            return Status.OK_STATUS;
        }
    }

    private String gitBranch = "main";
    private boolean agree = true;
    private boolean unchanged = true;
    private Runnable whileAsking = () ->
    {
        // Nothing happens while the question is on screen.
    };
    private Runnable whileConnecting = () ->
    {
        // Nothing happens while the CI transport is created.
    };
    private final List<AnalysisTarget> questions = new ArrayList<>();
    private final List<AnalysisTarget> uploads = new ArrayList<>();
    private final List<List<String>> commands = new ArrayList<>();
    private IProject project;
    private Path stateLocation;
    private final List<String> statuses = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger successes = new AtomicInteger();
    private final FakeClient client = new FakeClient();
    private final FakeTrigger trigger = new FakeTrigger();
    private final List<Integer> requestedTimeouts = new ArrayList<>();

    @Before
    public void setUp() throws CoreException, IOException
    {
        project = ResourcesPlugin.getWorkspace().getRoot().getProject("analysis-job-test");
        if (!project.exists())
        {
            project.create(new NullProgressMonitor());
        }
        project.open(new NullProgressMonitor());
        stateLocation = Files.createTempDirectory("sonarq-analysis-job");
    }

    @After
    public void tearDown() throws CoreException
    {
        project.delete(true, true, new NullProgressMonitor());
    }

    private AnalysisJob job(AnalysisLaunchConfig config, ProjectBinding binding, String branch, String ciSecret)
    {
        AnalysisRequest request = new AnalysisRequest(project, binding,
            SonarConnection.of("https://sonar.example.com", "squ_token", 42), config, ciSecret, stateLocation,
            client);
        gitBranch = branch;
        return new RecordingJob(request);
    }

    private AnalysisJob ciJob(String branch, String ciSecret)
    {
        return job(new AnalysisLaunchConfig(AnalysisLaunchMode.CI_TRIGGER, "", CI_URL + CI_QUERY, ""),
            binding(), branch, ciSecret);
    }

    private AnalysisJob scannerJob(String scannerPath)
    {
        return scannerJob(scannerPath, "main");
    }

    private AnalysisJob scannerJob(String scannerPath, String branch)
    {
        return job(new AnalysisLaunchConfig(AnalysisLaunchMode.LOCAL_PATH, scannerPath, "", ""), binding(), branch,
            "");
    }

    /** A job in a scanner mode, used to drive the post-scan polling directly. */
    private AnalysisJob pollingJob()
    {
        return job(new AnalysisLaunchConfig(AnalysisLaunchMode.LOCAL_AUTO, "", "", ""), binding(), "main", "");
    }

    private static ProjectBinding binding()
    {
        return new ProjectBinding("proj", "", "");
    }

    private String lastStatus()
    {
        assertFalse("no status was reported", statuses.isEmpty());
        return statuses.get(statuses.size() - 1);
    }

    // --- CI trigger dispatch -------------------------------------------------------------------------

    @Test
    public void ciTriggerReportsTheServerStatusAndReleasesTheTransport()
    {
        trigger.status = 201;

        IStatus result = ciJob("main", "Bearer ci").run(new NullProgressMonitor());

        assertSame(Status.OK_STATUS, result);
        assertEquals(NLS.bind(Messages.Analysis_CiTriggered, Integer.valueOf(201)), lastStatus());
        assertTrue("the CI transport owns a selector thread and must be closed (M2)", trigger.closed);
    }

    @Test
    public void ciTriggerPassesTheBranchSecretAndConnectionTimeout()
    {
        ciJob("feature/x", "Bearer ci-secret").run(new NullProgressMonitor());

        assertEquals(CI_URL + CI_QUERY, trigger.urlTemplate);
        assertEquals("feature/x", trigger.branch);
        assertEquals("Bearer ci-secret", trigger.secretHeader);
        assertEquals(List.of(Integer.valueOf(42)), requestedTimeouts);
    }

    /** A detached HEAD means the main branch, which has to be confirmed and passed on by name. */
    @Test
    public void ciTriggerForAnUnknownLocalBranchAsksAndNamesTheMainBranch()
    {
        ciJob(null, "").run(new NullProgressMonitor());

        assertEquals(List.of(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "main", null, "main")),
            questions);
        assertEquals("main", trigger.branch);
    }

    @Test
    public void ciTriggerIsNotSentWhenTheUserDeclines()
    {
        agree = false;

        assertSame(Status.CANCEL_STATUS, ciJob("main", "").run(new NullProgressMonitor()));

        assertFalse(trigger.triggered);
    }

    @Test
    public void ciTriggerIsRefusedWhenTheEditionIsUnknown()
    {
        client.edition = "";

        ciJob("feature/x", "").run(new NullProgressMonitor());

        assertFalse(trigger.triggered);
        assertEquals(Messages.Analysis_Refused_EditionUnknown, lastStatus());
    }

    @Test
    public void ciTriggerPassesTheLocalBranchToAServerWithoutBranches()
    {
        client.edition = "community";

        ciJob("feature/x", "").run(new NullProgressMonitor());

        assertEquals(List.of(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "feature/x", "main")),
            questions);
        assertEquals("feature/x", trigger.branch);
    }

    /** An empty ref would make the CI server pick a branch itself. */
    @Test
    public void ciTriggerNeverSubstitutesAnEmptyBranchIntoTheUrl()
    {
        client.edition = "community";

        job(new AnalysisLaunchConfig(AnalysisLaunchMode.CI_TRIGGER, "", CI_URL + "?ref={branch}", ""), binding(),
            null, "").run(new NullProgressMonitor());

        assertFalse(trigger.triggered);
        assertTrue(questions.isEmpty());
        assertEquals(Messages.Analysis_CiBranchUnknown, lastStatus());
    }

    private AnalysisJob ciJobWithoutPlaceholder(String branch)
    {
        return job(new AnalysisLaunchConfig(AnalysisLaunchMode.CI_TRIGGER, "", CI_URL + "?ref=main", ""), binding(),
            branch, "");
    }

    /** A new local branch overwrites nothing, but this pipeline never hears about it. */
    @Test
    public void aPipelineThatIsNotToldTheBranchIsStartedOnlyAfterAQuestion()
    {
        ciJobWithoutPlaceholder("feature/x").run(new NullProgressMonitor());

        assertEquals(List.of(new AnalysisTarget(AnalysisTarget.Kind.PIPELINE_DECIDES, null, "feature/x", "main")),
            questions);
        assertTrue(trigger.triggered);
    }

    @Test
    public void aPipelineThatIsNotToldTheBranchIsNotStartedWhenTheUserDeclines()
    {
        agree = false;

        assertSame(Status.CANCEL_STATUS, ciJobWithoutPlaceholder("feature/x").run(new NullProgressMonitor()));

        assertFalse(trigger.triggered);
    }

    @Test
    public void cancellingRightBeforeTheTriggerSendsNothing()
    {
        IProgressMonitor monitor = new NullProgressMonitor();
        whileConnecting = () -> monitor.setCanceled(true);

        assertSame(Status.CANCEL_STATUS, ciJob("feature/x", "").run(monitor));

        assertFalse(trigger.triggered);
        assertTrue(trigger.closed);
    }

    // --- where the upload goes -----------------------------------------------------------------------

    private AnalysisJob uploadJob(String branch)
    {
        return scannerJob(existingFile().toString(), branch);
    }

    private static String branchArgument(List<String> command)
    {
        return command.stream().filter(argument -> argument.startsWith("-Dsonar.branch.name=")).findFirst()
            .orElse(null);
    }

    private void assertRefused(String message)
    {
        assertTrue("nothing may be uploaded", uploads.isEmpty());
        assertTrue("there is no target to ask about", questions.isEmpty());
        assertEquals(message, lastStatus());
    }

    /** The original defect: with nothing loaded in the view the branch name was dropped. */
    @Test
    public void aFeatureBranchIsAlwaysUploadedUnderItsOwnName()
    {
        uploadJob("feature/x").run(new NullProgressMonitor());

        assertEquals("asked again right before the start", List.of("proj", "proj"), client.listedProjects);
        assertTrue("a new branch overwrites nothing", questions.isEmpty());
        assertEquals("-Dsonar.branch.name=feature/x", branchArgument(commands.get(0)));
    }

    @Test
    public void anExistingBranchIsUploadedUnderItsOwnNameAfterAQuestion()
    {
        uploadJob("develop").run(new NullProgressMonitor());

        assertEquals(AnalysisTarget.Kind.EXISTING_BRANCH, questions.get(0).kind());
        assertEquals("-Dsonar.branch.name=develop", branchArgument(commands.get(0)));
    }

    @Test
    public void theMainBranchIsUploadedOnlyAfterAQuestion()
    {
        uploadJob("main").run(new NullProgressMonitor());

        assertEquals(List.of(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "main", "main", "main")),
            questions);
        assertEquals(questions, uploads);
    }

    @Test
    public void aDetachedHeadIsUploadedToMainOnlyAfterAQuestion()
    {
        uploadJob(null).run(new NullProgressMonitor());

        assertEquals(List.of(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "main", null, "main")),
            questions);
        assertEquals("-Dsonar.branch.name=main", branchArgument(commands.get(0)));
    }

    @Test
    public void aServerWithoutBranchesGetsNoBranchNameAndAlwaysAQuestion()
    {
        client.edition = "community";

        uploadJob("feature/x").run(new NullProgressMonitor());

        assertEquals(List.of(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "feature/x", "main")),
            questions);
        assertNull(branchArgument(commands.get(0)));
    }

    @Test
    public void decliningUploadsNothing()
    {
        agree = false;

        assertSame(Status.CANCEL_STATUS, uploadJob("main").run(new NullProgressMonitor()));

        assertEquals(1, questions.size());
        assertTrue(uploads.isEmpty());
    }

    /** A job cancelled while the question is open must not act on a late "yes". */
    @Test
    public void cancellingWhileAskingUploadsNothing()
    {
        IProgressMonitor monitor = new NullProgressMonitor();
        whileAsking = () -> monitor.setCanceled(true);

        assertSame(Status.CANCEL_STATUS, uploadJob("main").run(monitor));

        assertTrue(uploads.isEmpty());
    }

    @Test
    public void switchingTheBranchWhileAskingRefusesTheUpload()
    {
        whileAsking = () -> gitBranch = "feature/other";

        uploadJob("main").run(new NullProgressMonitor());

        assertTrue(uploads.isEmpty());
        assertEquals(Messages.Analysis_BranchChanged, lastStatus());
    }

    /** Another branch became the main one while the scanner was being installed. */
    @Test
    public void aTargetThatChangesOnTheServerBeforeTheStartRefusesTheUpload()
    {
        client.branchesFromTheSecondCall = List.of(new BranchInfo("feature/x", true));

        uploadJob("feature/x").run(new NullProgressMonitor());

        assertRefused(Messages.Analysis_TargetChanged);
    }

    /** The same key may exist on the new server, and a new branch needs no confirmation. */
    @Test
    public void settingsThatChangeBeforeTheStartRefuseTheUpload()
    {
        unchanged = false;

        uploadJob("feature/x").run(new NullProgressMonitor());

        assertRefused(Messages.Analysis_SettingsChanged);
    }

    @Test
    public void settingsThatChangeWhileAskingStartNoPipeline()
    {
        whileAsking = () -> unchanged = false;

        ciJob("main", "").run(new NullProgressMonitor());

        assertFalse(trigger.triggered);
        assertEquals(Messages.Analysis_SettingsChanged, lastStatus());
    }

    @Test
    public void aBranchNameTheScannerWouldExpandRefusesTheUpload()
    {
        uploadJob("${sonar.projectVersion}").run(new NullProgressMonitor());

        assertRefused(Messages.Analysis_Refused_ExpandableName);
    }

    /** The client reports 401, 403 and 404 as an empty edition. */
    @Test
    public void anUnknownEditionRefusesTheUpload()
    {
        client.edition = "";

        uploadJob("feature/x").run(new NullProgressMonitor());

        assertRefused(Messages.Analysis_Refused_EditionUnknown);
    }

    /** The client reports 400 and 404 as an empty branch list. */
    @Test
    public void anEmptyBranchListRefusesTheUpload()
    {
        client.branches = List.of();

        uploadJob("feature/x").run(new NullProgressMonitor());

        assertRefused(NLS.bind(Messages.Analysis_Refused_MainBranchUnknown, "proj"));
    }

    @Test
    public void aFailedEditionRequestRefusesTheUpload()
    {
        client.editionFailure = new SonarServerException(500, "HTTP 500");

        uploadJob("feature/x").run(new NullProgressMonitor());

        assertRefused(NLS.bind(Messages.Analysis_Refused_RequestFailed,
            ServerFailureMessages.headline(client.editionFailure)));
    }

    @Test
    public void aFailedBranchRequestRefusesTheUpload()
    {
        client.branchesFailure = new SonarServerException(403, "HTTP 403");

        uploadJob("feature/x").run(new NullProgressMonitor());

        assertRefused(NLS.bind(Messages.Analysis_Refused_RequestFailed,
            ServerFailureMessages.headline(client.branchesFailure)));
    }

    @Test
    public void anUnreadableBranchAnswerRefusesTheUpload()
    {
        client.branchesRuntimeFailure = new IllegalStateException("not JSON");

        uploadJob("feature/x").run(new NullProgressMonitor());

        assertRefused(NLS.bind(Messages.Analysis_Refused_RequestFailed, "not JSON"));
    }

    @Test
    public void extraArgumentsThatRedirectTheUploadRefuseIt()
    {
        job(new AnalysisLaunchConfig(AnalysisLaunchMode.LOCAL_PATH, existingFile().toString(), "",
            "-Dsonar.branch.name=main"), binding(), "feature/x", "").run(new NullProgressMonitor());

        assertRefused(Messages.Analysis_ExtraArgsTarget);
    }

    /** The branch fixed in the project properties wins over git. */
    @Test
    public void theFixedBranchOfTheProjectIsUsedInsteadOfGit()
    {
        AnalysisRequest request = new AnalysisRequest(project, new ProjectBinding("proj", "release/1", ""),
            SonarConnection.of("https://sonar.example.com", "squ_token", 42),
            new AnalysisLaunchConfig(AnalysisLaunchMode.LOCAL_AUTO, "", "", ""), "", stateLocation, client);

        assertEquals("release/1", new AnalysisJob(request, () -> true, (target, cancelled) -> false,
            successes::incrementAndGet, statuses::add).localBranch());
    }

    /** The user may go on editing while the scanner runs, but two scanner runs of a project must not overlap. */
    @Test
    public void theAnalysisRuleConflictsOnlyWithAnotherAnalysisOfTheProject()
    {
        AnalysisJob job = uploadJob("main");

        assertFalse(job.getRule().isConflicting(project));
        assertTrue(job.getRule().isConflicting(uploadJob("main").getRule()));
    }

    @Test
    public void ciTriggerReportsANonSuccessStatusAsAFailureAndStillReleasesTheTransport()
    {
        trigger.status = 403;

        ciJob("main", "").run(new NullProgressMonitor());

        assertEquals(NLS.bind(Messages.Analysis_CiFailed, "403"), lastStatus());
        assertTrue(trigger.closed);
    }

    @Test
    public void ciTriggerReportsATransportFailureWithoutLeakingTheTriggerToken()
    {
        trigger.failure = new IOException("POST " + CI_URL + "?token=glptt-1 failed");

        IStatus result = ciJob("main", "").run(new NullProgressMonitor());

        assertSame(Status.OK_STATUS, result);
        assertFalse(lastStatus(), lastStatus().contains("glptt-1"));
        assertTrue(lastStatus(), lastStatus().contains(CI_URL));
        assertTrue(trigger.closed);
    }

    @Test
    public void ciTriggerReportsARuntimeFailureWithoutLeakingTheCiSecret()
    {
        trigger.runtimeFailure = new IllegalArgumentException("bad header value: Bearer ci-secret");

        ciJob("main", "Bearer ci-secret").run(new NullProgressMonitor());

        assertFalse(lastStatus(), lastStatus().contains("ci-secret"));
        assertTrue(trigger.closed);
    }

    // --- pre-flight checks before a scanner is launched ----------------------------------------------

    @Test
    public void serverFailureWhileCheckingLanguagesIsReportedNotThrown()
    {
        client.languagesFailure = new SonarServerException(500, "server is down");

        IStatus result = scannerJob("").run(new NullProgressMonitor());

        assertSame(Status.OK_STATUS, result);
        assertEquals(ServerFailureMessages.headline(client.languagesFailure), lastStatus());
    }

    @Test
    public void aServerWithoutTheBslPluginIsReportedAndNoScannerIsResolved()
    {
        client.languages = Set.of("java", "js");

        scannerJob(existingFile().toString()).run(new NullProgressMonitor());

        assertEquals(Messages.Analysis_NoBslOnServer, lastStatus());
    }

    @Test
    public void aBlankScannerPathIsReportedAsScannerNotFound()
    {
        scannerJob("").run(new NullProgressMonitor());

        assertEquals(Messages.Analysis_ScannerNotFound, lastStatus());
    }

    @Test
    public void aScannerPathThatIsNotAFileIsReportedAsScannerNotFound()
    {
        scannerJob(stateLocation.resolve("no-such-scanner").toString()).run(new NullProgressMonitor());

        assertEquals(Messages.Analysis_ScannerNotFound, lastStatus());
    }

    /**
     * The catch-all of {@link AnalysisJob#run}: an unexpected runtime failure must reach the status line as
     * a scrubbed message rather than escaping as a job error, and must never carry a credential with it.
     */
    @Test
    public void anUnexpectedRuntimeFailureIsReportedScrubbedInsteadOfEscaping()
    {
        client.languagesRuntimeFailure = new IllegalStateException("boom, token=squ_leaked");

        IStatus result = scannerJob("").run(new NullProgressMonitor());

        assertSame(Status.OK_STATUS, result);
        assertFalse(lastStatus(), lastStatus().contains("squ_leaked"));
        assertTrue(lastStatus(), lastStatus().startsWith(NLS.bind(Messages.IssuesView_Status_Error, "")));
    }

    /** The status line and the log, which prints the message of a logged exception as well. */
    @Test
    public void unexpectedFailuresNeverShowTheServerToken()
    {
        StringBuffer logged = new StringBuffer();
        ILogListener listener = (status, plugin) ->
            logged.append(status.getMessage()).append(status.getException()).append('\n');
        Platform.addLogListener(listener);
        try
        {
            client.languagesRuntimeFailure = new IllegalStateException("bad value squ_token");
            scannerJob("").run(new NullProgressMonitor());
            client.languagesRuntimeFailure = null;
            client.branchesRuntimeFailure = new IllegalStateException("bad value squ_token");
            scannerJob("").run(new NullProgressMonitor());
        }
        finally
        {
            Platform.removeLogListener(listener);
        }

        assertTrue(logged.toString(), logged.toString().contains("bad value"));
        assertFalse(logged.toString(), logged.toString().contains("squ_token"));
        assertFalse(statuses.toString(), statuses.toString().contains("squ_token"));
    }

    // --- cancellation of server calls and of the start -----------------------------------------------

    /** Answers a path as a busy server while the user cancels, and with {@code body} when asked again. */
    private static void cancelDuring(StubSonarServer server, String path, IProgressMonitor monitor, String body)
    {
        server.on(path, exchange ->
        {
            boolean first = !monitor.isCanceled();
            monitor.setCanceled(true);
            exchange.getResponseHeaders().add("Retry-After", "0");
            StubSonarServer.answer(exchange, first ? 503 : 200, first ? "" : body);
        });
    }

    private AnalysisRequest requestTo(StubSonarServer server, SonarHttpClient http)
    {
        return new AnalysisRequest(project, binding(), SonarConnection.of(server.url(), "squ_token", 30),
            new AnalysisLaunchConfig(AnalysisLaunchMode.LOCAL_PATH, existingFile().toString(), "", ""), "",
            stateLocation, http);
    }

    @Test
    public void cancellingStopsTheRetriesOfThePreflightRequest() throws IOException
    {
        IProgressMonitor monitor = new NullProgressMonitor();
        try (StubSonarServer server = new StubSonarServer();
            SonarHttpClient http = new SonarHttpClient(SonarConnection.of(server.url(), "squ_token", 30)))
        {
            cancelDuring(server, "/api/languages/list", monitor, "{\"languages\":[]}");

            assertSame(Status.CANCEL_STATUS, new RecordingJob(requestTo(server, http)).run(monitor));

            assertEquals(1, server.requests().size());
        }
    }

    @Test
    public void cancellingStopsTheRetriesOfTheTaskRequest() throws IOException
    {
        Path workDir = workDirWithTask("ceTaskId=" + TASK_ID + "\n");
        IProgressMonitor monitor = new NullProgressMonitor();
        try (StubSonarServer server = new StubSonarServer();
            SonarHttpClient http = new SonarHttpClient(SonarConnection.of(server.url(), "squ_token", 30)))
        {
            server.respond("/api/languages/list", 200, "{\"languages\":[{\"key\":\"bsl\"}]}");
            server.respond("/api/navigation/global", 200, "{\"edition\":\"developer\"}");
            server.respond("/api/project_branches/list", 200,
                "{\"branches\":[{\"name\":\"main\",\"isMain\":true}]}");
            cancelDuring(server, "/api/ce/task", monitor, "{\"task\":{\"status\":\"IN_PROGRESS\"}}");
            AnalysisJob job = new RecordingJob(requestTo(server, http))
            {
                @Override
                IStatus runProcessAndAwait(Path executable, AnalysisTarget target, IProgressMonitor progress)
                {
                    return awaitServerProcessing(workDir, progress);
                }
            };

            assertSame(Status.CANCEL_STATUS, job.run(monitor));

            assertEquals(1, server.requests().stream().filter(uri -> uri.startsWith("/api/ce/task")).count());
        }
    }

    /** However the scanner ends, the file with the certificates that was made for it does not stay. */
    @Test
    public void theCertificatesForTheScannerAreDeletedAfterTheRun() throws Exception
    {
        Network before = Network.current();
        String certificates = TestCertificates.get().issuerFile().toString();
        Network.use(new Network(_ -> ProxyRoute.DIRECT, () -> certificates));
        try
        {
            assertStoreDeletedAfter(() -> OptionalInt.of(0));
            assertStoreDeletedAfter(OptionalInt::empty);
            assertStoreDeletedAfter(() ->
            {
                throw new IOException("the scanner cannot be started");
            });
            assertStoreDeletedAfter(() ->
            {
                throw new OperationCanceledException();
            });
            assertStoreDeletedAfter(() ->
            {
                throw new InterruptedException();
            });
        }
        finally
        {
            Network.use(before);
        }
    }

    private void assertStoreDeletedAfter(Callable<OptionalInt> end)
    {
        List<Path> stores = new ArrayList<>();
        AnalysisRequest request = new AnalysisRequest(project, binding(),
            SonarConnection.of("https://sonar.example.com", "squ_token", 42),
            new AnalysisLaunchConfig(AnalysisLaunchMode.LOCAL_AUTO, "", "", ""), "", stateLocation, client);
        AnalysisJob job = new AnalysisJob(request, () -> true, (target, cancelled) -> true, () ->
        {
        }, statuses::add, timeout -> trigger, FAST_POLLING)
        {
            @Override
            OptionalInt runProcess(ScannerLaunch launch, IProgressMonitor monitor)
                throws IOException, InterruptedException
            {
                assertTrue(Files.exists(launch.trustStore()));
                stores.add(launch.trustStore());
                try
                {
                    return end.call();
                }
                catch (IOException | InterruptedException | RuntimeException e)
                {
                    throw e;
                }
                catch (Exception e)
                {
                    throw new AssertionError(e);
                }
            }
        };
        try
        {
            job.runProcessAndAwait(stateLocation.resolve("sonar-scanner"),
                new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "main", "main", "main"),
                new NullProgressMonitor());
        }
        catch (IOException | InterruptedException | OperationCanceledException e)
        {
            // One of the ends to test.
        }
        assertEquals(1, stores.size());
        assertFalse(Files.exists(stores.get(0)));
    }

    /** The executable does not exist, so without the check this would fail with an IOException. */
    @Test
    public void aCancelledJobDoesNotStartTheProcess()
    {
        IProgressMonitor monitor = new NullProgressMonitor();
        monitor.setCanceled(true);
        ProcessBuilder builder = new ProcessBuilder(stateLocation.resolve("no-such-scanner").toString());

        assertThrows(OperationCanceledException.class, () -> AnalysisJob.startProcess(builder, monitor));
    }

    // --- report-task.txt handover and Compute Engine polling -----------------------------------------

    private Path workDirWithTask(String content) throws IOException
    {
        Path workDir = Files.createDirectories(stateLocation.resolve("scannerwork"));
        Files.writeString(workDir.resolve("report-task.txt"), content, StandardCharsets.UTF_8);
        return workDir;
    }

    @Test
    public void aRunWithoutAReportTaskFileFinishesRightAwayAndRefreshesTheView() throws IOException
    {
        Path workDir = Files.createDirectories(stateLocation.resolve("empty-work"));

        IStatus result = pollingJob().awaitServerProcessing(workDir, new NullProgressMonitor());

        assertSame(Status.OK_STATUS, result);
        assertEquals(Messages.Analysis_Done, lastStatus());
        assertEquals(1, successes.get());
        assertTrue("no task id means nothing to poll", client.polledTaskIds.isEmpty());
    }

    @Test
    public void pollsTheTaskFromTheReportUntilItSucceedsAndOnlyThenRefreshesTheView() throws IOException
    {
        Path workDir = workDirWithTask("projectKey=proj\nceTaskId=" + TASK_ID + "\n");
        client.tasks.add(new CeTask("PENDING", ""));
        client.tasks.add(new CeTask("IN_PROGRESS", ""));
        client.tasks.add(new CeTask("SUCCESS", ""));

        IStatus result = pollingJob().awaitServerProcessing(workDir, new NullProgressMonitor());

        assertSame(Status.OK_STATUS, result);
        assertEquals(List.of(TASK_ID, TASK_ID, TASK_ID), client.polledTaskIds);
        assertEquals(Messages.Analysis_ServerProcessing, statuses.get(0));
        assertEquals(Messages.Analysis_Done, lastStatus());
        assertEquals(1, successes.get());
    }

    @Test
    public void aFailedTaskReportsItsErrorMessageAndDoesNotRefreshTheView() throws IOException
    {
        Path workDir = workDirWithTask("ceTaskId=" + TASK_ID + "\n");
        client.tasks.add(new CeTask("FAILED", "Not enough memory on the server"));

        IStatus result = pollingJob().awaitServerProcessing(workDir, new NullProgressMonitor());

        assertSame(Status.OK_STATUS, result);
        assertEquals("Not enough memory on the server", lastStatus());
        assertEquals(0, successes.get());
    }

    @Test
    public void aFailedTaskWithoutAMessageReportsItsStatus() throws IOException
    {
        Path workDir = workDirWithTask("ceTaskId=" + TASK_ID + "\n");
        client.tasks.add(new CeTask("CANCELED", ""));

        pollingJob().awaitServerProcessing(workDir, new NullProgressMonitor());

        assertEquals("CANCELED", lastStatus());
        assertEquals(0, successes.get());
    }

    /**
     * Exhausting the budget must be said out loud: the status line otherwise keeps the "server is
     * processing the report" text for the rest of the session.
     */
    @Test
    public void anExhaustedPollingBudgetIsReportedAsATimeout() throws IOException
    {
        Path workDir = workDirWithTask("ceTaskId=" + TASK_ID + "\n");
        AnalysisRequest request = new AnalysisRequest(project, binding(),
            SonarConnection.of("https://sonar.example.com", "squ_token", 42),
            new AnalysisLaunchConfig(AnalysisLaunchMode.LOCAL_AUTO, "", "", ""), "", stateLocation, client);
        // A budget of 60 ms exercises the same code path as the production ten minutes, without spending them;
        // the reported figure is derived from the budget, so it reads as "within 0 min" here.
        AnalysisJob shortBudget = new AnalysisJob(request, () -> true, (target, cancelled) -> true,
            successes::incrementAndGet, statuses::add, timeout -> trigger, new AnalysisJob.PollingBudget(60L, 5L));

        IStatus result = shortBudget.awaitServerProcessing(workDir, new NullProgressMonitor());

        assertSame(Status.OK_STATUS, result);
        assertEquals(NLS.bind(Messages.Analysis_ServerTimeout, Long.valueOf(0L)), lastStatus());
        assertEquals(0, successes.get());
        assertTrue("the budget must have been spent polling", client.polledTaskIds.size() > 1);
    }

    @Test
    public void aServerFailureWhilePollingIsReportedAndStopsThePolling() throws IOException
    {
        Path workDir = workDirWithTask("ceTaskId=" + TASK_ID + "\n");
        client.ceFailure = new SonarServerException(503, "gateway timeout");

        IStatus result = pollingJob().awaitServerProcessing(workDir, new NullProgressMonitor());

        assertSame(Status.OK_STATUS, result);
        assertEquals(ServerFailureMessages.headline(client.ceFailure), lastStatus());
        assertEquals(1, client.polledTaskIds.size());
        assertEquals(0, successes.get());
    }

    @Test
    public void aCancelledMonitorStopsThePollingWithoutRefreshingTheView() throws IOException
    {
        Path workDir = workDirWithTask("ceTaskId=" + TASK_ID + "\n");
        IProgressMonitor monitor = new NullProgressMonitor();
        monitor.setCanceled(true);

        AnalysisJob job = pollingJob();

        IStatus result = job.awaitServerProcessing(workDir, monitor);

        assertSame(Status.CANCEL_STATUS, result);
        assertTrue("the view must say that the server keeps processing the report", job.uploaded());
        assertTrue(client.polledTaskIds.isEmpty());
        assertEquals(0, successes.get());
    }

    // --- scanner base directory and sonar.sources ----------------------------------------------------

    @Test
    public void withoutAPathPrefixTheProjectLocationIsTheBaseDirectory()
    {
        AnalysisJob.SourceRoot root = scannerJob("").resolveSourceRoot();

        assertEquals(project.getLocation().toFile().toPath(), root.baseDir());
        assertEquals("src", root.sources());
    }

    @Test
    public void withAPathPrefixTheRepositoryRootIsTheBaseDirectoryAndTheSourcesArePrefixed() throws IOException
    {
        Path projectDir = project.getLocation().toFile().toPath();
        Files.createDirectories(projectDir.resolve(".git"));
        AnalysisJob prefixed = job(new AnalysisLaunchConfig(AnalysisLaunchMode.LOCAL_PATH, "", "", ""),
            new ProjectBinding("proj", "", "conf/"), "main", "");

        AnalysisJob.SourceRoot root = prefixed.resolveSourceRoot();

        assertEquals(projectDir, root.baseDir());
        assertEquals("conf/src", root.sources());
    }

    @Test
    public void theRepositoryRootIsFoundByWalkingUp() throws IOException
    {
        Path repo = Files.createDirectories(stateLocation.resolve("repo"));
        Files.createDirectories(repo.resolve(".git"));
        Path deep = Files.createDirectories(repo.resolve("a/b/c"));

        assertEquals(repo, AnalysisJob.findRepositoryRoot(deep.toFile()));
    }

    /** A worktree file, not a directory, is a repository root too (linked worktrees, submodules). */
    @Test
    public void aGitFileCountsAsARepositoryRoot() throws IOException
    {
        Path repo = Files.createDirectories(stateLocation.resolve("worktree"));
        Files.writeString(repo.resolve(".git"), "gitdir: ../real/.git", StandardCharsets.UTF_8);

        assertEquals(repo, AnalysisJob.findRepositoryRoot(repo.resolve("src").toFile()));
    }

    @Test
    public void theUpwardWalkGivesUpInsteadOfClimbingToTheFilesystemRoot() throws IOException
    {
        Path repo = Files.createDirectories(stateLocation.resolve("far"));
        Files.createDirectories(repo.resolve(".git"));
        Path deep = Files.createDirectories(repo.resolve("1/2/3/4/5/6/7/8/9/10/11/12"));

        assertNull(AnalysisJob.findRepositoryRoot(deep.toFile()));
        assertNotNull(AnalysisJob.findRepositoryRoot(repo.resolve("1/2/3").toFile()));
    }

    private Path existingFile()
    {
        try
        {
            return Files.createFile(stateLocation.resolve("scanner-" + System.nanoTime()));
        }
        catch (IOException e)
        {
            throw new IllegalStateException(e);
        }
    }
}
