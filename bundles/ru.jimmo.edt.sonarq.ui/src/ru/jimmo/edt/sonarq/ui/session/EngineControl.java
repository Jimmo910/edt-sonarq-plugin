/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;

import org.eclipse.core.runtime.Platform;

import com.google.gson.JsonParseException;

import ru.jimmo.edt.sonarq.core.live.LiveConfiguration;
import ru.jimmo.edt.sonarq.core.live.LiveConfigurations;
import ru.jimmo.edt.sonarq.core.live.LiveEngineState;
import ru.jimmo.edt.sonarq.core.live.LiveFailure;
import ru.jimmo.edt.sonarq.core.live.LiveResult;
import ru.jimmo.edt.sonarq.core.live.MirrorChanges;
import ru.jimmo.edt.sonarq.core.localanalysis.DownloadProgress;
import ru.jimmo.edt.sonarq.core.serverdata.QualityProfile;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus.OffReason;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus.Problem;

/**
 * Runs the live engine of one session: installs it, prepares the mirror and the rules, starts it when there is
 * something to analyse, feeds it one text at a time and restarts it when the rules or the metadata changed.
 *
 * <p>One text at a time, because the engine works on one anyway, and so the next one is always the most important at
 * that moment.
 *
 * <p>Changed metadata: a running engine does not notice them. The mirror is refreshed shortly after a change, but a
 * restart costs up to a minute, so it is done only when objects or modules appeared or disappeared, or a common module
 * (its context decides what can be called from where) or the configuration itself (its compatibility and modality modes)
 * was changed. The rules that compare the text with other properties are off, see {@link LiveConfigurations}. And not
 * more often than every {@link #RESTART_PAUSE} milliseconds.
 *
 * <p>One thing at a time writes the mirror: a preparation or a refresh. The next one waits for the end of the last one,
 * also of a cancelled one.
 *
 * <p>Must be used on the lane of the session, except for the methods of {@link EngineSlot.Client}.
 */
final class EngineControl implements EngineSlot.Client
{
    /** The shortest time between two starts because of changed metadata, in milliseconds. */
    static final long RESTART_PAUSE = 10 * 60_000L;

    /** How long to collect changes of the metadata, in milliseconds. */
    static final long METADATA_PAUSE = 5_000;

    /** The first pause after a failed installation, in milliseconds. */
    static final long INSTALL_RETRY = 5 * 60_000L;

    private static final long LONGEST_INSTALL_RETRY = 60 * 60_000L;

    private static final Duration STOP_BUDGET = Duration.ofSeconds(2);

    private static final String CONFIGURATION_FILE = ".bsl-language-server.json"; //$NON-NLS-1$

    private static final String RUSSIAN = "ru"; //$NON-NLS-1$

    private static final String ENGLISH = "en"; //$NON-NLS-1$

    private final SessionContext context;

    private final EngineHost host;

    private final EngineSlot slot;

    private final ChangedModules modules;

    private final LaneTimer metadataTimer;

    private final LaneTimer restartTimer;

    private final LaneTimer installTimer;

    private final Backoff installBackoff = new Backoff(INSTALL_RETRY, LONGEST_INSTALL_RETRY);

    /** Why the engine must not run, {@code null} when it may. */
    private OffReason forbidden = OffReason.NOT_BOUND;

    private SessionSettings settings;

    private Path source;

    /** Whether the rules are known: from the server, or because there will be none. */
    private boolean rulesKnown;

    /** The rules of the server, or {@code null} to use the local settings. */
    private QualityProfile profile;

    /** Whether the local settings only stand in for the rules of the server. */
    private boolean localRules;

    private EngineStatus status = EngineStatus.off(OffReason.NOT_BOUND);

    /** Whether the slot was asked. */
    private boolean requested;

    private boolean granted;

    /** The preparation that runs, or {@code null}. */
    private Background.Cancellation preparing;

    /** The refresh of the mirror for a running engine, or {@code null}. */
    private Background.Cancellation refreshing;

    /** Whether a preparation or a refresh is writing the mirror, perhaps a cancelled one that has not ended yet. */
    private boolean mirrorBusy;

    /** Whether the metadata changed while the mirror was being written. */
    private boolean refreshWanted;

    private LiveAnalyzer engine;

    private LiveEngineState engineState;

    /** Whether the running engine ended its process because it was idle. */
    private boolean sleeping;

    /** What the running engine was made of. */
    private Prepared running;

    /** Whether an engine is being stopped. */
    private boolean stopping;

    /** Identifies the last engine with its rules and metadata, {@code null} before the first one. */
    private String identity;

    /** Grows when the metadata changed, or the engine had answered without knowing them. */
    private int generation;

    private boolean newGeneration;

    /** Whether the results come from rules or metadata that changed since, so that an engine is needed for them. */
    private boolean outdated;

    private long startedAt;

    /** Whether the engine was prepared again because its file was gone, and has not worked since. */
    private boolean preparedAgain;

    private boolean relevantMetadata;

    private LiveTask task;

    private CompletableFuture<LiveResult> answer;

    /** Completed when the last engine has stopped after {@link #close()}. */
    private CompletableFuture<Void> closed;

    /**
     * @param context the session, not {@code null}
     * @param host provides the engine, not {@code null}
     * @param slot decides which session may run one, not {@code null}
     * @param modules the modules to analyse, not {@code null}
     */
    EngineControl(SessionContext context, EngineHost host, EngineSlot slot, ChangedModules modules)
    {
        this.context = context;
        this.host = host;
        this.slot = slot;
        this.modules = modules;
        this.metadataTimer = context.timer(this::refreshMirror);
        this.restartTimer = context.timer(this::restart);
        this.installTimer = context.timer(this::retry);
    }

    EngineStatus status()
    {
        return localRules ? status.withLocalRules() : status;
    }

    /**
     * Allows or forbids the engine.
     *
     * @param reason why it must not run, or {@code null} when it may
     */
    void setForbidden(OffReason reason)
    {
        if (forbidden != reason)
        {
            forbidden = reason;
            update();
        }
    }

    /**
     * Takes other settings. After a failure they may help, so the engine is tried again.
     *
     * @param newSettings the settings, not {@code null}
     * @param newSource the folder of the sources, not {@code null}
     */
    void setSettings(SessionSettings newSettings, Path newSource)
    {
        boolean same = settings != null && settings.hasSameEngine(newSettings) && newSource.equals(source);
        settings = newSettings;
        source = newSource;
        if (!same)
        {
            clearFailure();
            restart();
        }
    }

    /** Forgets the rules, because the project was bound to another one. */
    void forgetRules()
    {
        rulesKnown = false;
        profile = null;
        localRules = false;
    }

    /**
     * Takes the rules. A running engine is restarted when they lead to another configuration.
     *
     * @param newProfile the profile of the server, or {@code null} for the local settings
     */
    void setRules(QualityProfile newProfile)
    {
        setRules(newProfile, false);
    }

    private void setRules(QualityProfile newProfile, boolean standIn)
    {
        if (localRules != standIn)
        {
            localRules = standIn;
            context.stateChanged().run();
        }
        boolean same = rulesKnown && Objects.equals(profile, newProfile);
        rulesKnown = true;
        profile = newProfile;
        if (same)
        {
            return;
        }
        if (status.problem() == Problem.CONFIGURATION)
        {
            clearFailure();
        }
        if (engine != null)
        {
            compareRules();
        }
        else
        {
            outdated |= identity != null;
        }
        update();
    }

    /** Uses the rules known so far, or the local settings: the server will not tell now. */
    void rulesUnavailable()
    {
        if (!rulesKnown)
        {
            setRules(null, true);
        }
    }

    /** Tries again after a failure. */
    void retry()
    {
        clearFailure();
        update();
    }

    /**
     * Ends the engine or its preparation, because its files are to be deleted. The results stay, and the next engine is
     * prepared as soon as there is something to analyse.
     */
    void interrupt()
    {
        cancelPreparation();
        endEngine();
        update();
    }

    /**
     * Records that metadata or the set of modules changed on the disk.
     *
     * @param relevant whether an object or a module appeared or disappeared, or a common module or the configuration
     *     itself was changed
     */
    void metadataChanged(boolean relevant)
    {
        // Before a start the mirror is refreshed anyway.
        if (engine != null || preparing != null)
        {
            relevantMetadata |= relevant;
            metadataTimer.restart(METADATA_PAUSE);
        }
    }

    /** Looks what is to be done: to be called when the work for the engine has changed. */
    void update()
    {
        if (closed != null || settings == null)
        {
            return;
        }
        if (forbidden != null)
        {
            stop();
            clearFailure();
            setStatus(EngineStatus.off(forbidden));
        }
        else if (status.kind() == EngineStatus.Kind.FAILED)
        {
            // Waits for a retry.
            return;
        }
        else if (engine != null)
        {
            work();
        }
        else if (preparing == null && !stopping)
        {
            startWhenNeeded();
        }
    }

    private void startWhenNeeded()
    {
        if (!modules.hasWork() && !(outdated && modules.hasResults()))
        {
            // The slot stays: nobody else needs it as long as nobody asks.
            setStatus(EngineStatus.off(OffReason.NO_CHANGES));
        }
        else if (!granted)
        {
            if (!requested)
            {
                requested = true;
                setStatus(EngineStatus.off(OffReason.OTHER_PROJECT));
                slot.request(this);
            }
        }
        else if (!rulesKnown)
        {
            setStatus(EngineStatus.PREPARING);
        }
        else
        {
            prepare();
        }
    }

    @Override
    public void granted()
    {
        context.lane().execute(() ->
        {
            // The request may have been withdrawn meanwhile.
            granted = requested && slot.isOwner(this);
            update();
        });
    }

    @Override
    public void revoked()
    {
        context.lane().execute(() ->
        {
            stop();
            if (status.kind() != EngineStatus.Kind.FAILED && status.kind() != EngineStatus.Kind.OFF)
            {
                setStatus(EngineStatus.off(OffReason.OTHER_PROJECT));
            }
            update();
        });
    }

    /**
     * Stops the engine for good.
     *
     * @return completed when its process has ended, never {@code null}
     */
    CompletableFuture<Void> close()
    {
        if (closed == null)
        {
            closed = new CompletableFuture<>();
            stop();
            if (!stopping)
            {
                closed.complete(null);
            }
        }
        return closed;
    }

    private void setStatus(EngineStatus newStatus)
    {
        if (!status.equals(newStatus))
        {
            status = newStatus;
            context.stateChanged().run();
        }
    }

    private void clearFailure()
    {
        installTimer.cancel();
        if (status.kind() == EngineStatus.Kind.FAILED)
        {
            setStatus(EngineStatus.off(OffReason.NO_CHANGES));
        }
    }

    private void fail(Problem problem, LiveFailure failure, String detail)
    {
        setStatus(EngineStatus.failed(problem, failure, detail));
        Platform.getLog(EngineControl.class).warn("Live analysis of " + context.host().name() //$NON-NLS-1$
            + " failed: " + problem + ' ' + (failure != null ? failure.reason() : "") //$NON-NLS-1$ //$NON-NLS-2$
            + ": " + detail); //$NON-NLS-1$
        modules.engineFailed();
        stop();
        if (problem == Problem.INSTALLATION)
        {
            installTimer.restart(installBackoff.failed());
        }
    }

    /** Installs, mirrors and configures in the background; the engine is started on the lane. */
    private void prepare()
    {
        setStatus(EngineStatus.PREPARING);
        if (mirrorBusy)
        {
            // The end of that work leads here again.
            return;
        }
        Request request = new Request(settings, profile, source, context.host().name(), context.host().folder());
        InstallMonitor monitor = new InstallMonitor(context.scheduler()::now);
        monitor.progress = (read, total) -> context.lane().execute(() ->
        {
            if (preparing == monitor)
            {
                setStatus(EngineStatus.installing(read, total));
            }
        });
        preparing = monitor;
        mirrorBusy = true;
        refreshWanted = false;
        relevantMetadata = false;
        context.background().run(monitor, cancellation -> prepare(request, monitor),
            (prepared, failure) -> prepared(monitor, prepared, failure));
    }

    private Prepared prepare(Request request, InstallMonitor monitor) throws PreparationException
    {
        LiveConfiguration configuration = configure(request);
        Path executable;
        try
        {
            if (!host.isInstalled(request.settings()))
            {
                monitor.downloaded(0, 0);
            }
            executable = host.install(request.settings(), monitor);
        }
        catch (IOException e)
        {
            // An engine of the user is only looked up.
            throw new PreparationException(
                request.settings().executable() == null ? Problem.INSTALLATION : Problem.ENGINE_FILE, e);
        }
        context.lane().execute(() ->
        {
            if (preparing == monitor)
            {
                installBackoff.succeeded();
                setStatus(EngineStatus.PREPARING);
            }
        });
        try
        {
            EngineHost.Mirror mirror = host.refreshMirror(request.project(), request.source(), monitor::isCanceled);
            return new Prepared(request, configuration.fingerprint(), executable, mirror.changes().any(),
                host.create(executable, mirror.root(), configuration));
        }
        catch (IOException e)
        {
            throw new PreparationException(Problem.MIRROR, e);
        }
    }

    private static LiveConfiguration configure(Request request) throws PreparationException
    {
        try
        {
            QualityProfile rules = request.profile();
            if (rules != null)
            {
                // Messages are compared with those of the server, whose plug-in writes Russian ones by default.
                return LiveConfigurations.fromProfile(rules.pages(), rules.key(), RUSSIAN);
            }
            String language = RUSSIAN.equals(Locale.getDefault().getLanguage()) ? RUSSIAN : ENGLISH;
            return LiveConfigurations.fromLocalSettings(request.settings().disabledRules(),
                projectConfiguration(request), language);
        }
        catch (IOException | JsonParseException e)
        {
            throw new PreparationException(Problem.CONFIGURATION, e);
        }
    }

    /** Reads the configuration file of the project, as the full local analysis does. */
    private static String projectConfiguration(Request request) throws IOException
    {
        for (Path folder : List.of(request.folder(), request.source()))
        {
            Path file = folder.resolve(CONFIGURATION_FILE);
            if (Files.isRegularFile(file))
            {
                return Files.readString(file, StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private void prepared(InstallMonitor monitor, Prepared prepared, Exception failure)
    {
        mirrorBusy = false;
        if (preparing != monitor)
        {
            update();
            return;
        }
        preparing = null;
        if (failure instanceof PreparationException problem)
        {
            fail(problem.problem, null, String.valueOf(problem.getCause()));
        }
        else if (failure != null)
        {
            // What the engine is made of comes from files, so anything unforeseen is most likely there.
            fail(Problem.MIRROR, null, failure.toString());
        }
        else if (!Objects.equals(prepared.request().profile(), profile))
        {
            newGeneration |= prepared.mirrorChanged();
            update();
        }
        else
        {
            start(prepared);
            if (refreshWanted)
            {
                refreshMirror();
            }
        }
    }

    private void start(Prepared prepared)
    {
        running = prepared;
        engine = prepared.engine();
        engineState = null;
        sleeping = false;
        startedAt = context.scheduler().now();
        if (identity != null && (prepared.mirrorChanged() || newGeneration))
        {
            generation++;
        }
        newGeneration = false;
        outdated = false;
        identify();
        LiveAnalyzer started = engine;
        started.addListener((state, failure) -> context.lane().execute(() -> stateChanged(started, state, failure)));
        started.start();
    }

    /** Drops all results when they come from another engine, other rules or other metadata. */
    private void identify()
    {
        String next = running.executable() + "|" + running.fingerprint() + '|' + generation; //$NON-NLS-1$
        if (next.equals(identity))
        {
            return;
        }
        if (identity != null)
        {
            context.issues().engineChanged();
        }
        identity = next;
        modules.engineChanged(next);
    }

    private void stateChanged(LiveAnalyzer origin, LiveEngineState state, Optional<LiveFailure> failure)
    {
        if (origin != engine)
        {
            return;
        }
        LiveEngineState before = engineState;
        engineState = state;
        switch (state)
        {
            case STARTING ->
            {
                sleeping = false;
                setStatus(failure.map(EngineStatus::restarting).orElse(EngineStatus.PREPARING));
                if (before == LiveEngineState.READY && failure.isEmpty())
                {
                    // It answered before it had read the workspace.
                    withdrawTask();
                    generation++;
                    identify();
                }
            }
            case READY ->
            {
                preparedAgain = false;
                setStatus(EngineStatus.READY);
                work();
            }
            case STOPPED ->
            {
                sleeping = true;
                work();
            }
            case STOPPING ->
            {
                // An idle engine ends by itself; it is still ready for the user.
            }
            case FAILED -> engineFailed(failure.orElse(null));
        }
    }

    private void engineFailed(LiveFailure failure)
    {
        boolean fileGone = failure != null && failure.reason() == LiveFailure.Reason.LAUNCH_FAILED
            && !Files.exists(running.executable());
        if (fileGone && settings.executable() == null && !preparedAgain)
        {
            // It was deleted or updated since the preparation.
            preparedAgain = true;
            restart();
        }
        else if (fileGone && settings.executable() != null)
        {
            fail(Problem.ENGINE_FILE, null, failure.detail());
        }
        else
        {
            fail(Problem.ENGINE, failure, failure != null ? failure.detail() : ""); //$NON-NLS-1$
        }
    }

    /** Gives the engine the next text, unless it is busy with one that is still needed. */
    private void work()
    {
        if (task != null && !modules.isNeeded(task))
        {
            withdrawTask();
        }
        if (task != null || engine == null)
        {
            return;
        }
        if (sleeping)
        {
            if (modules.hasWork())
            {
                sleeping = false;
                engine.start();
            }
            return;
        }
        LiveTask next = engineState == LiveEngineState.READY ? modules.nextTask() : null;
        if (next != null)
        {
            task = next;
            answer = engine.analyze(next.modulePath(), LiveTask.join(next.text()));
            answer.whenComplete((result, error) -> context.lane().execute(() -> answered(next, result)));
        }
    }

    private void answered(LiveTask finished, LiveResult result)
    {
        if (finished != task)
        {
            return;
        }
        task = null;
        answer = null;
        if (result != null)
        {
            modules.accept(finished, result);
        }
        if (result == null || result.status() != LiveResult.Status.ENGINE_STOPPED)
        {
            work();
        }
        // Otherwise the new state of the engine comes next.
    }

    private void withdrawTask()
    {
        CompletableFuture<LiveResult> withdrawn = answer;
        task = null;
        answer = null;
        if (withdrawn != null)
        {
            withdrawn.cancel(true);
        }
    }

    private void compareRules()
    {
        Prepared compared = running;
        Request request = new Request(settings, profile, source, context.host().name(), context.host().folder());
        context.background().run(monitor -> configure(request).fingerprint(), (fingerprint, failure) ->
        {
            if (running == compared && Objects.equals(profile, request.profile())
                && !compared.fingerprint().equals(fingerprint))
            {
                // Rules that cannot be read fail once more in the preparation, where the failure becomes the state.
                restart();
            }
        });
    }

    /** Refreshes the mirror for the running engine. Whatever changes meanwhile leads to one more refresh. */
    private void refreshMirror()
    {
        if (mirrorBusy)
        {
            // The files may have been copied before they changed.
            refreshWanted = true;
            return;
        }
        if (engine == null)
        {
            return;
        }
        mirrorBusy = true;
        refreshWanted = false;
        Prepared current = running;
        String project = context.host().name();
        Path sources = source;
        refreshing = context.background().run(
            monitor -> host.refreshMirror(project, sources, monitor::isCanceled).changes(),
            (changes, failure) -> mirrorRefreshed(current, changes, failure));
    }

    private void mirrorRefreshed(Prepared refreshed, MirrorChanges changes, Exception failure)
    {
        mirrorBusy = false;
        refreshing = null;
        // A refresh that failed may have changed something too. It is tried again with the next change and before the
        // next start.
        newGeneration |= failure != null || changes.any();
        if (failure == null && running == refreshed
            && (relevantMetadata || changes.created() + changes.removed() > 0))
        {
            relevantMetadata = false;
            restartTimer.startUnlessRunning(startedAt + RESTART_PAUSE - context.scheduler().now());
        }
        if (refreshWanted && engine != null)
        {
            refreshMirror();
        }
        else
        {
            update();
        }
    }

    /** Ends the engine or its preparation, but keeps the slot, and starts again to make all results anew. */
    private void restart()
    {
        outdated |= identity != null;
        cancelPreparation();
        endEngine();
        update();
    }

    /** Ends the engine or its preparation and gives the slot back, as soon as the process has ended. */
    private void stop()
    {
        cancelPreparation();
        endEngine();
        requested = false;
        granted = false;
        if (!stopping)
        {
            slot.release(this);
        }
    }

    private void cancelPreparation()
    {
        if (preparing != null)
        {
            preparing.cancel();
            preparing = null;
            // It may have changed the mirror already.
            newGeneration = true;
        }
    }

    private void endEngine()
    {
        metadataTimer.cancel();
        restartTimer.cancel();
        refreshWanted = false;
        if (refreshing != null)
        {
            // The next start refreshes the mirror anyway.
            refreshing.cancel();
        }
        if (engine == null)
        {
            return;
        }
        LiveAnalyzer ending = engine;
        engine = null;
        engineState = null;
        running = null;
        withdrawTask();
        stopping = true;
        context.background().runToEnd(() -> ending.close(STOP_BUDGET), this::ended);
    }

    private void ended()
    {
        stopping = false;
        if (!granted)
        {
            slot.release(this);
        }
        if (closed != null)
        {
            closed.complete(null);
        }
        else
        {
            update();
        }
    }

    /**
     * What an engine is prepared from.
     *
     * @param settings the settings
     * @param profile the rules of the server, or {@code null}
     * @param source the folder of the sources
     * @param project the name of the workspace project
     * @param folder its folder
     */
    private record Request(SessionSettings settings, QualityProfile profile, Path source, String project, Path folder)
    {
    }

    /**
     * An engine that can be started.
     *
     * @param request what it was made from
     * @param fingerprint identifies the rules
     * @param executable the launcher
     * @param mirrorChanged whether the metadata changed since the mirror was refreshed last
     * @param engine the engine
     */
    private record Prepared(Request request, String fingerprint, Path executable, boolean mirrorChanged,
        LiveAnalyzer engine)
    {
    }

    /** Tells which step of the preparation failed; the cause is always there. */
    private static final class PreparationException extends Exception
    {
        private static final long serialVersionUID = 1L;

        private final Problem problem;

        PreparationException(Problem problem, Exception cause)
        {
            super(cause);
            this.problem = problem;
        }
    }

    /** Follows a download, but does not report every piece of it. */
    private static final class InstallMonitor extends Background.Cancellation implements DownloadProgress
    {
        private static final long REPORT_PAUSE = 300;

        private final LongSupplier clock;

        private DownloadProgress progress;

        private long nextReport;

        InstallMonitor(LongSupplier clock)
        {
            this.clock = clock;
            this.nextReport = clock.getAsLong();
        }

        @Override
        public void downloaded(long bytesRead, long totalBytes)
        {
            long now = clock.getAsLong();
            if (now >= nextReport || bytesRead == totalBytes)
            {
                nextReport = now + REPORT_PAUSE;
                progress.downloaded(bytesRead, totalBytes);
            }
        }
    }
}
