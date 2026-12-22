/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.ISchedulingRule;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.osgi.util.NLS;
import org.eclipse.ui.console.ConsolePlugin;
import org.eclipse.ui.console.IConsole;
import org.eclipse.ui.console.IConsoleManager;
import org.eclipse.ui.console.MessageConsole;
import org.eclipse.ui.console.MessageConsoleStream;

import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchMode;
import ru.jimmo.edt.sonarq.core.analysis.CiTriggerClient;
import ru.jimmo.edt.sonarq.core.analysis.ICiTrigger;
import ru.jimmo.edt.sonarq.core.analysis.Processes;
import ru.jimmo.edt.sonarq.core.analysis.ReportTaskParser;
import ru.jimmo.edt.sonarq.core.analysis.ScannerCommandBuilder;
import ru.jimmo.edt.sonarq.core.analysis.ScannerInstaller;
import ru.jimmo.edt.sonarq.core.analysis.ScannerLaunch;
import ru.jimmo.edt.sonarq.core.analysis.SecretScrubber;
import ru.jimmo.edt.sonarq.core.analysis.TimeoutDownloads;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.mapping.GitBranchDetector;
import ru.jimmo.edt.sonarq.core.model.CeTask;
import ru.jimmo.edt.sonarq.core.provider.AnalysisTarget;
import ru.jimmo.edt.sonarq.core.provider.AnalysisTargetException;
import ru.jimmo.edt.sonarq.core.provider.AnalysisTargetResolver;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;

/**
 * Runs a SonarQube analysis for one project as a user-visible background job.
 *
 * <p>The job supports three launch modes carried by the {@link AnalysisRequest}: triggering an
 * external CI pipeline ({@link AnalysisLaunchMode#CI_TRIGGER}), or running the SonarScanner CLI
 * either from a managed download ({@link AnalysisLaunchMode#LOCAL_AUTO}) or a user-provided path
 * ({@link AnalysisLaunchMode#LOCAL_PATH}). All progress and failures are surfaced through the
 * {@code statusReporter}.
 *
 * <p>Before anything is uploaded or triggered the job asks the server where the result would land (see
 * {@link AnalysisTargetResolver}). When that cannot be established the run is refused, and when the result
 * would, or may, overwrite existing data the {@link AnalysisConfirmation} decides. A scanner run asks the
 * server once more right before the start, because installing the scanner takes long enough for the answer to
 * change. Changed settings refuse the run as well, because the result could land in a project of another server.
 * On a successful scanner run the {@code onSuccess} callback is invoked from the job thread.
 */
public class AnalysisJob extends Job
{
    private static final String BSL_LANGUAGE = "bsl"; //$NON-NLS-1$
    private static final String CONSOLE_NAME = "SonarQube Analysis"; //$NON-NLS-1$
    private static final String CONSOLE_PUMP_THREAD = "sonarq-scanner-output"; //$NON-NLS-1$
    private static final String SCANNERWORK_DIR = "scannerwork"; //$NON-NLS-1$
    private static final String GIT_DIR = ".git"; //$NON-NLS-1$
    private static final String DEFAULT_SOURCES = "src"; //$NON-NLS-1$
    private static final String SOURCES_SUFFIX = "/src"; //$NON-NLS-1$
    private static final String BRANCH_PLACEHOLDER = "{branch}"; //$NON-NLS-1$
    private static final String TRAILING_SLASHES = "/+$"; //$NON-NLS-1$

    private static final int HTTP_OK_MIN = 200;
    private static final int HTTP_OK_MAX = 300;
    private static final int MAX_GIT_WALK = 10;
    private static final long PROCESS_POLL_MILLIS = 500L;
    private static final long PUMP_JOIN_MILLIS = 2000L;
    private static final long POLL_STEP_MILLIS = 200L;
    private static final long MILLIS_PER_MINUTE = 60L * 1000L;

    /** The Compute Engine polling budget used in production: ten minutes, probed every three seconds. */
    private static final PollingBudget DEFAULT_POLLING = new PollingBudget(10L * MILLIS_PER_MINUTE, 3000L);

    private final AnalysisRequest request;
    private final BooleanSupplier unchanged;
    private final AnalysisConfirmation confirmation;
    private final Runnable onSuccess;
    private final Consumer<String> statusReporter;
    private final IntFunction<ICiTrigger> ciTriggerFactory;
    private final PollingBudget polling;
    private volatile boolean uploaded;

    /**
     * Creates the job.
     *
     * @param request the launch inputs, not {@code null}
     * @param unchanged tells in the job thread whether the settings still are those of the request, not {@code null}
     * @param confirmation asked in the job thread before existing server data is overwritten, not {@code null}
     * @param onSuccess invoked in the job thread only on a successful scanner-path run, not {@code null}
     * @param statusReporter receives user-facing status text; must be thread-safe, not {@code null}
     */
    public AnalysisJob(AnalysisRequest request, BooleanSupplier unchanged, AnalysisConfirmation confirmation,
        Runnable onSuccess, Consumer<String> statusReporter)
    {
        this(request, unchanged, confirmation, onSuccess, statusReporter, CiTriggerClient::new, DEFAULT_POLLING);
    }

    /**
     * Creates the job with the CI transport and the Compute Engine polling budget supplied from outside.
     *
     * <p>Package-private: it exists so the headless test fragment can drive the CI trigger path against a
     * fake transport and exhaust the polling budget in milliseconds instead of ten minutes. Production code
     * uses the five-argument constructor.
     *
     * @param request the launch inputs, not {@code null}
     * @param unchanged tells in the job thread whether the settings still are those of the request, not {@code null}
     * @param confirmation asked in the job thread before existing server data is overwritten, not {@code null}
     * @param onSuccess invoked in the job thread only on a successful scanner-path run, not {@code null}
     * @param statusReporter receives user-facing status text; must be thread-safe, not {@code null}
     * @param ciTriggerFactory builds the CI transport from the connection timeout, not {@code null}
     * @param polling the Compute Engine polling budget, not {@code null}
     */
    AnalysisJob(AnalysisRequest request, BooleanSupplier unchanged, AnalysisConfirmation confirmation,
        Runnable onSuccess, Consumer<String> statusReporter, IntFunction<ICiTrigger> ciTriggerFactory,
        PollingBudget polling)
    {
        super(Messages.AnalysisJob_Name);
        this.request = request;
        this.unchanged = unchanged;
        this.confirmation = confirmation;
        this.onSuccess = onSuccess;
        this.statusReporter = statusReporter;
        this.ciTriggerFactory = ciTriggerFactory;
        this.polling = polling;
        setUser(true);
        // Two runs of one project would race over its scannerwork directory. A refresh does not touch it, so
        // the rule must not conflict with a refresh: that would hold the refresh until the scanner is done.
        setRule(new ScannerRule(request.project().getName()));
    }

    /**
     * Tells whether the report has been handed to the server, which then processes it whatever happens to
     * this job.
     *
     * @return {@code true} once the upload is complete
     */
    boolean uploaded()
    {
        return uploaded;
    }

    @Override
    protected IStatus run(IProgressMonitor monitor)
    {
        try
        {
            return RequestCancellation.callWith(monitor,
                () -> request.config().mode() == AnalysisLaunchMode.CI_TRIGGER ? runCiTrigger(monitor)
                    : runScanner(monitor));
        }
        catch (OperationCanceledException e)
        {
            return Status.CANCEL_STATUS;
        }
        catch (SonarServerException e)
        {
            report(failureText(e));
            return Status.OK_STATUS;
        }
        catch (RuntimeException e)
        {
            // The log prints the message of a logged exception too, so only its stack trace is passed on.
            String safe = scrub(String.valueOf(e));
            RuntimeException logged = new RuntimeException(safe);
            logged.setStackTrace(e.getStackTrace());
            Platform.getLog(getClass()).error(safe, logged);
            report(NLS.bind(Messages.IssuesView_Status_Error, safe));
            return Status.OK_STATUS;
        }
    }

    /**
     * Asks the server where this analysis would land. Every failure to find out is reported and refuses the
     * run; it never degrades to an upload without a branch name.
     *
     * @return the target, or {@code null} when the run was refused
     */
    private AnalysisTarget resolveTarget()
    {
        report(Messages.Analysis_CheckingTarget);
        String projectKey = request.binding().projectKey();
        try
        {
            return AnalysisTargetResolver.resolve(request.client(), projectKey, localBranch());
        }
        catch (AnalysisTargetException e)
        {
            report(AnalysisTargetMessages.refusal(e.reason(), projectKey));
        }
        catch (OperationCanceledException e)
        {
            throw e;
        }
        catch (SonarServerException e)
        {
            report(NLS.bind(Messages.Analysis_Refused_RequestFailed, failureText(e)));
        }
        catch (RuntimeException e)
        {
            Platform.getLog(getClass()).warn(scrub(detail(e)));
            report(NLS.bind(Messages.Analysis_Refused_RequestFailed, scrub(detail(e))));
        }
        return null;
    }

    /**
     * Logs a failed server call and explains it in one line for the status.
     *
     * @param e the failure, not {@code null}
     * @return the localized explanation without credentials, never {@code null}
     */
    private String failureText(SonarServerException e)
    {
        Platform.getLog(getClass()).warn(scrub(ServerFailureMessages.describe(e)));
        return scrub(ServerFailureMessages.headline(e));
    }

    private String scrub(String text)
    {
        return SecretScrubber.scrub(text, request.connection().token(), request.ciSecret());
    }

    /**
     * Lets the user decide when the target already holds data.
     *
     * @param target the target, not {@code null}
     * @param monitor the progress monitor, not {@code null}
     * @throws OperationCanceledException if the user declined or the job was cancelled
     */
    private void confirm(AnalysisTarget target, IProgressMonitor monitor)
    {
        boolean agreed = !monitor.isCanceled()
            && (!target.needsConfirmation() || confirmation.confirm(target, monitor::isCanceled));
        if (!agreed || monitor.isCanceled())
        {
            throw new OperationCanceledException();
        }
    }

    /**
     * Determines the branch being analyzed: the fixed one of the project, else the checked-out one.
     *
     * <p>Package-private so the headless test fragment can replace the git lookup.
     *
     * @return the branch, or {@code null} for a detached HEAD or a project outside git
     */
    String localBranch()
    {
        String fixed = request.binding().branchOverride();
        if (!fixed.isEmpty())
        {
            return fixed;
        }
        IPath location = request.project().getLocation();
        return location != null ? GitBranchDetector.detectBranch(location.toFile()).orElse(null) : null;
    }

    /**
     * Triggers the configured CI pipeline, reporting the outcome via the status line.
     *
     * <p>Nothing is uploaded from here, but the pipeline analyzes the branch it is started for, so the same
     * target check and confirmation apply. The branch passed on is the confirmed target; on a server without
     * branches it is the local one. A URL without the branch placeholder leaves the choice to the pipeline,
     * which is always confirmed.
     *
     * <p>The transport is closed on every path (try-with-resources): it owns a selector thread, and one
     * click on "Analyze" used to leak one (review minor M2).
     *
     * @param monitor the progress monitor, not {@code null}
     * @return {@link Status#OK_STATUS}
     * @throws OperationCanceledException if the user declined or the job was cancelled
     */
    private IStatus runCiTrigger(IProgressMonitor monitor)
    {
        AnalysisTarget target = resolveTarget();
        if (target == null)
        {
            return Status.OK_STATUS;
        }
        boolean branchPassed = request.config().ciUrl().contains(BRANCH_PLACEHOLDER);
        String branch = target.ciBranch() != null ? target.ciBranch() : ""; //$NON-NLS-1$
        if (branch.isEmpty() && branchPassed)
        {
            // An empty ref makes some CI servers build their default branch.
            report(Messages.Analysis_CiBranchUnknown);
            return Status.OK_STATUS;
        }
        confirm(branchPassed ? target : target.decidedByPipeline(), monitor);
        if (!unchanged.getAsBoolean())
        {
            report(Messages.Analysis_SettingsChanged);
            return Status.OK_STATUS;
        }
        try (ICiTrigger trigger = ciTriggerFactory.apply(request.connection().timeoutSeconds()))
        {
            checkCancelled(monitor);
            int status = trigger.trigger(request.config().ciUrl(), branch, request.ciSecret());
            if (status >= HTTP_OK_MIN && status < HTTP_OK_MAX)
            {
                report(NLS.bind(Messages.Analysis_CiTriggered, Integer.valueOf(status)));
            }
            else
            {
                report(NLS.bind(Messages.Analysis_CiFailed, String.valueOf(status)));
            }
        }
        catch (OperationCanceledException e)
        {
            throw e;
        }
        catch (IOException | RuntimeException e)
        {
            // RuntimeException is caught here, not by the generic handler in run(), precisely so a failure
            // quoting the token-bearing URL (URI.create throws IllegalArgumentException with the whole URL
            // in its message) never reaches Platform.getLog unscrubbed.
            report(NLS.bind(Messages.Analysis_CiFailed, scrub(detail(e))));
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            report(NLS.bind(Messages.Analysis_CiFailed, scrub(detail(e))));
        }
        return Status.OK_STATUS;
    }

    private static void checkCancelled(IProgressMonitor monitor)
    {
        if (monitor.isCanceled())
        {
            throw new OperationCanceledException();
        }
    }

    /**
     * Runs the SonarScanner CLI and waits for the server to process the report.
     *
     * @param monitor the progress monitor, checked for cancellation, not {@code null}
     * @return the job status
     */
    private IStatus runScanner(IProgressMonitor monitor)
    {
        if (ScannerCommandBuilder.overridesTarget(request.config().extraArgs()))
        {
            report(Messages.Analysis_ExtraArgsTarget);
            return Status.OK_STATUS;
        }
        Set<String> languages;
        try
        {
            languages = request.client().serverLanguages();
        }
        catch (SonarServerException e)
        {
            report(failureText(e));
            return Status.OK_STATUS;
        }
        if (!languages.contains(BSL_LANGUAGE))
        {
            report(Messages.Analysis_NoBslOnServer);
            return Status.OK_STATUS;
        }

        AnalysisTarget target = resolveTarget();
        if (target == null)
        {
            return Status.OK_STATUS;
        }
        confirm(target, monitor);

        Path executable;
        try
        {
            executable = resolveExecutable(monitor);
        }
        catch (OperationCanceledException e)
        {
            return Status.CANCEL_STATUS;
        }
        catch (IOException e)
        {
            report(scrub(detail(e)));
            return Status.OK_STATUS;
        }
        if (executable == null)
        {
            report(Messages.Analysis_ScannerNotFound);
            return Status.OK_STATUS;
        }

        // The dialog and the scanner download take time: what was confirmed may no longer hold.
        AnalysisTarget current = resolveTarget();
        if (current == null)
        {
            return Status.OK_STATUS;
        }
        if (!Objects.equals(target.localBranch(), current.localBranch()))
        {
            report(Messages.Analysis_BranchChanged);
            return Status.OK_STATUS;
        }
        if (!target.sameUpload(current))
        {
            report(Messages.Analysis_TargetChanged);
            return Status.OK_STATUS;
        }
        if (!unchanged.getAsBoolean())
        {
            report(Messages.Analysis_SettingsChanged);
            return Status.OK_STATUS;
        }
        report(Messages.Analysis_ScannerRunning);
        try
        {
            return runProcessAndAwait(executable, current, monitor);
        }
        catch (OperationCanceledException e)
        {
            return Status.CANCEL_STATUS;
        }
        catch (IOException e)
        {
            report(scrub(detail(e)));
            return Status.OK_STATUS;
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            return Status.CANCEL_STATUS;
        }
    }

    /**
     * Resolves the scanner executable for the configured mode.
     *
     * @param monitor the progress monitor for a managed download, not {@code null}
     * @return the executable path, or {@code null} when a user-provided path is missing or invalid
     * @throws IOException if a managed download or unpack fails
     */
    private Path resolveExecutable(IProgressMonitor monitor) throws IOException
    {
        if (request.config().mode() == AnalysisLaunchMode.LOCAL_PATH)
        {
            String path = request.config().scannerPath();
            if (path == null || path.isBlank())
            {
                return null;
            }
            Path candidate = Path.of(path);
            return Files.isRegularFile(candidate) ? candidate : null;
        }
        return ScannerInstaller.ensureScanner(request.stateLocation(), TimeoutDownloads::open, monitor);
    }

    /**
     * Launches the scanner process, streams its output to the console and awaits the server report.
     *
     * <p>Package-private so the headless test fragment can observe that it is, or is not, reached without
     * starting a process.
     *
     * @param executable the scanner executable, not {@code null}
     * @param target the confirmed target, not {@code null}
     * @param monitor the progress monitor, not {@code null}
     * @return the job status
     * @throws IOException if the process cannot be started or the work directory cannot be created
     * @throws InterruptedException if the job thread is interrupted while waiting for the process
     */
    IStatus runProcessAndAwait(Path executable, AnalysisTarget target, IProgressMonitor monitor)
        throws IOException, InterruptedException
    {
        Path workDir = request.stateLocation().resolve(SCANNERWORK_DIR).resolve(request.project().getName());
        Files.createDirectories(workDir);
        OptionalInt exit;
        try (ScannerLaunch launch = scannerLaunch(executable, target, workDir))
        {
            exit = runProcess(launch, monitor);
        }
        if (exit.isEmpty())
        {
            return Status.CANCEL_STATUS;
        }
        if (exit.getAsInt() != 0)
        {
            report(NLS.bind(Messages.Analysis_ScannerFailed, Integer.valueOf(exit.getAsInt())));
            return Status.OK_STATUS;
        }
        return awaitServerProcessing(workDir, monitor);
    }

    /**
     * Runs an assembled scanner. When this returns or throws, the process has ended or was told to.
     *
     * <p>Package-private for the headless test fragment.
     *
     * @param launch the invocation, not {@code null}
     * @param monitor the progress monitor, not {@code null}
     * @return the exit code, empty when the job was cancelled
     * @throws IOException if the process cannot be started
     * @throws InterruptedException if the job thread is interrupted while waiting for the process
     */
    OptionalInt runProcess(ScannerLaunch launch, IProgressMonitor monitor) throws IOException, InterruptedException
    {
        ProcessBuilder builder = new ProcessBuilder(launch.command());
        builder.environment().putAll(launch.environment());
        builder.directory(launch.directory().toFile());
        builder.redirectErrorStream(true);

        MessageConsole console = findOrCreateConsole();
        console.activate();
        Process process = startProcess(builder, monitor);
        Thread pump = new Thread(() -> pumpToConsole(process, console), CONSOLE_PUMP_THREAD);
        pump.setDaemon(true);
        pump.start();
        try
        {
            while (!process.waitFor(PROCESS_POLL_MILLIS, TimeUnit.MILLISECONDS))
            {
                if (monitor.isCanceled())
                {
                    Processes.terminate(process);
                    join(pump);
                    return OptionalInt.empty();
                }
            }
        }
        catch (InterruptedException e)
        {
            // The job thread gave up waiting; the scanner (which still holds the token) must not run on.
            Processes.terminate(process);
            join(pump);
            throw e;
        }
        join(pump);
        return OptionalInt.of(process.exitValue());
    }

    /**
     * Starts the scanner unless the job has been cancelled by now.
     *
     * <p>Package-private for the headless test fragment.
     *
     * @param builder the prepared process, not {@code null}
     * @param monitor the progress monitor, not {@code null}
     * @return the running process, never {@code null}
     * @throws IOException if the process cannot be started
     * @throws OperationCanceledException if the job is cancelled
     */
    static Process startProcess(ProcessBuilder builder, IProgressMonitor monitor) throws IOException
    {
        checkCancelled(monitor);
        return builder.start();
    }

    /**
     * Assembles the scanner invocation for a target.
     *
     * <p>Package-private for the headless test fragment.
     *
     * @param executable the scanner executable, not {@code null}
     * @param target the confirmed target, not {@code null}
     * @param workDir the scanner working directory, not {@code null}
     * @return the launch, never {@code null}
     * @throws IOException if the proxy settings cannot be used
     */
    ScannerLaunch scannerLaunch(Path executable, AnalysisTarget target, Path workDir) throws IOException
    {
        SourceRoot root = resolveSourceRoot();
        // The branch is named even when it is the main one: the scanner then never picks the target itself.
        return ScannerCommandBuilder.build(executable, request.connection(), request.binding().projectKey(),
            target.branch(), root.baseDir(), root.sources(), workDir, request.config().extraArgs());
    }

    /**
     * Polls the Compute Engine task produced by the scanner until it reaches a terminal state.
     *
     * <p>Polling is bounded by the {@link PollingBudget}; exhausting that budget is reported as a timeout
     * rather than passing silently, so the status line never keeps the "server is processing" text forever.
     *
     * <p>Package-private so the headless test fragment can drive the whole poll loop - report-task parsing,
     * terminal outcomes, cancellation and the timeout - against a fake server client.
     *
     * @param workDir the scanner working directory holding {@code report-task.txt}, not {@code null}
     * @param monitor the progress monitor, not {@code null}
     * @return the job status
     */
    IStatus awaitServerProcessing(Path workDir, IProgressMonitor monitor)
    {
        uploaded = true;
        Optional<String> taskId = ReportTaskParser.ceTaskId(workDir);
        if (taskId.isEmpty())
        {
            report(Messages.Analysis_Done);
            onSuccess.run();
            return Status.OK_STATUS;
        }
        report(Messages.Analysis_ServerProcessing);
        long deadline = System.currentTimeMillis() + polling.totalMillis();
        while (System.currentTimeMillis() < deadline)
        {
            if (monitor.isCanceled())
            {
                return Status.CANCEL_STATUS;
            }
            CeTask task;
            try
            {
                task = request.client().ceTaskStatus(taskId.get());
            }
            catch (SonarServerException e)
            {
                report(failureText(e));
                return Status.OK_STATUS;
            }
            if (task.terminal())
            {
                return finish(task);
            }
            if (!sleepCancelable(polling.intervalMillis(), monitor))
            {
                return Status.CANCEL_STATUS;
            }
        }
        // Falling out of the loop means the budget ran out while the task was still queued or running.
        // Say so: otherwise the status line keeps the "server is processing the report" text forever.
        report(NLS.bind(Messages.Analysis_ServerTimeout, Long.valueOf(polling.totalMillis() / MILLIS_PER_MINUTE)));
        return Status.OK_STATUS;
    }

    /**
     * Reports the outcome of a terminal Compute Engine task.
     *
     * @param task the terminal task, not {@code null}
     * @return {@link Status#OK_STATUS}
     */
    private IStatus finish(CeTask task)
    {
        if (task.success())
        {
            report(Messages.Analysis_Done);
            onSuccess.run();
        }
        else
        {
            String message = task.errorMessage();
            report(message == null || message.isEmpty() ? task.status() : scrub(message));
        }
        return Status.OK_STATUS;
    }

    /**
     * Resolves the scanner base directory and the {@code sonar.sources} path from the project binding.
     *
     * <p>With no path prefix the project location is the base directory and {@code src} the sources.
     * With a prefix, the base directory is the enclosing git repository root and the sources become
     * {@code <prefix>/src}; if no repository is found the project location is used without the prefix.
     *
     * <p>Package-private for the headless test fragment.
     *
     * @return the resolved base directory and sources, never {@code null}
     */
    SourceRoot resolveSourceRoot()
    {
        Path projectDir = request.project().getLocation().toFile().toPath();
        ProjectBinding binding = request.binding();
        if (binding.pathPrefix().isEmpty())
        {
            return new SourceRoot(projectDir, DEFAULT_SOURCES);
        }
        Path repoRoot = findRepositoryRoot(projectDir.toFile());
        if (repoRoot == null)
        {
            return new SourceRoot(projectDir, DEFAULT_SOURCES);
        }
        String prefix = binding.pathPrefix().replaceAll(TRAILING_SLASHES, ""); //$NON-NLS-1$
        return new SourceRoot(repoRoot, prefix + SOURCES_SUFFIX);
    }

    /**
     * Walks up from the given directory looking for a {@code .git} entry (directory or worktree file).
     *
     * <p>Package-private for the headless test fragment.
     *
     * @param start the directory to start from, not {@code null}
     * @return the repository root, or {@code null} if none is found within {@link #MAX_GIT_WALK} levels
     */
    static Path findRepositoryRoot(File start)
    {
        File current = start;
        for (int depth = 0; depth < MAX_GIT_WALK && current != null; depth++)
        {
            if (new File(current, GIT_DIR).exists())
            {
                return current.toPath();
            }
            current = current.getParentFile();
        }
        return null;
    }

    /**
     * Pumps the merged process output to the console, line by line, until the stream closes.
     *
     * @param process the running process, not {@code null}
     * @param console the target console, not {@code null}
     */
    private static void pumpToConsole(Process process, MessageConsole console)
    {
        try (MessageConsoleStream stream = console.newMessageStream();
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8)))
        {
            String line = reader.readLine();
            while (line != null)
            {
                stream.println(line);
                line = reader.readLine();
            }
        }
        catch (IOException e)
        {
            // The stream closes when the process is destroyed; nothing actionable to report here.
        }
    }

    /**
     * Finds the shared analysis console by name or creates it.
     *
     * @return the analysis console, never {@code null}
     */
    private static MessageConsole findOrCreateConsole()
    {
        IConsoleManager manager = ConsolePlugin.getDefault().getConsoleManager();
        for (IConsole existing : manager.getConsoles())
        {
            if (CONSOLE_NAME.equals(existing.getName()) && existing instanceof MessageConsole message)
            {
                return message;
            }
        }
        MessageConsole created = new MessageConsole(CONSOLE_NAME, null);
        manager.addConsoles(new IConsole[] {created});
        return created;
    }

    /**
     * Sleeps for the given duration in small steps, aborting early on cancellation.
     *
     * @param millis the total time to sleep, in milliseconds
     * @param monitor the progress monitor, not {@code null}
     * @return {@code true} if the full duration elapsed, {@code false} if cancelled or interrupted
     */
    private static boolean sleepCancelable(long millis, IProgressMonitor monitor)
    {
        long remaining = millis;
        while (remaining > 0)
        {
            if (monitor.isCanceled())
            {
                return false;
            }
            long chunk = Math.min(POLL_STEP_MILLIS, remaining);
            try
            {
                Thread.sleep(chunk);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                return false;
            }
            remaining -= chunk;
        }
        return true;
    }

    private static void join(Thread thread)
    {
        try
        {
            thread.join(PUMP_JOIN_MILLIS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    private static String detail(Throwable e)
    {
        String message = e.getMessage();
        return message != null && !message.isEmpty() ? message : e.getClass().getSimpleName();
    }

    private void report(String text)
    {
        statusReporter.accept(text);
    }

    /**
     * Serializes the analyses of one project, and nothing else.
     *
     * @param projectName the project name, not {@code null}
     */
    private record ScannerRule(String projectName) implements ISchedulingRule
    {
        @Override
        public boolean contains(ISchedulingRule rule)
        {
            return equals(rule);
        }

        @Override
        public boolean isConflicting(ISchedulingRule rule)
        {
            return equals(rule);
        }
    }

    /**
     * The scanner base directory and the {@code sonar.sources} value relative to it.
     *
     * @param baseDir the directory to run the scanner in, not {@code null}
     * @param sources the {@code sonar.sources} path relative to {@code baseDir}, not {@code null}
     */
    record SourceRoot(Path baseDir, String sources)
    {
    }

    /**
     * How long the Compute Engine task produced by a scanner run is polled for, and how long to wait
     * between two polls.
     *
     * @param totalMillis the total polling budget in milliseconds, positive
     * @param intervalMillis the wait between two polls in milliseconds, positive
     */
    record PollingBudget(long totalMillis, long intervalMillis)
    {
    }
}
