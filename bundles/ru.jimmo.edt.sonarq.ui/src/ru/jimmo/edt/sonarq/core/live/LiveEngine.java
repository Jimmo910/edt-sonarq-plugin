/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import org.eclipse.core.runtime.Platform;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

/**
 * Analyses single texts with a long-running BSL Language Server.
 *
 * <p>{@link #start()} creates a worker thread that owns the server process: it starts the process, waits until
 * the workspace is read, sends the requests one by one, restarts after a crash and ends the process when it is
 * idle. An idle engine starts again by itself with the next request; after {@link #stop(Duration)} or a final
 * failure only {@link #start()} does that.
 *
 * <p>A server that never reports progress is taken for ready after a silence. If it begins to read the workspace
 * after that, the engine goes back to {@link LiveEngineState#STARTING}, forgets the results computed meanwhile and
 * repeats the running request. Results already delivered are not recalled: a consumer that sees
 * {@code STARTING} after {@code READY} has to ask again.
 *
 * <p>All methods may be called from any thread, and none but {@link #stop(Duration)} and {@link #close()} waits
 * for the server. The mutable state is guarded by one lock, which is never held while a stream is used, a
 * process is ended or foreign code is called. Listeners and results are delivered on threads of their own, so
 * a callback may call the engine, even to stop it.
 */
public final class LiveEngine implements AutoCloseable
{
    private static final Duration CLOSE_BUDGET = Duration.ofSeconds(5);
    private static final Duration IDLE_STOP_BUDGET = Duration.ofSeconds(5);
    private static final int MAX_CACHED_RESULTS = 512;

    /**
     * How many times one server may turn out not to be ready: one that reports progress for every request must not
     * be waited for again and again.
     */
    private static final int MAX_LATE_LOADS = 3;

    private static final String TEXT_DOCUMENT = "textDocument"; //$NON-NLS-1$
    private static final String URI = "uri"; //$NON-NLS-1$
    private static final String VERSION = "version"; //$NON-NLS-1$
    private static final String TEXT = "text"; //$NON-NLS-1$
    private static final String EMPTY = ""; //$NON-NLS-1$

    private final LiveEngineSettings settings;
    private final Path root;
    private final BiFunction<JsonElement, LiveConfiguration, DiagnosticReport> parser;
    private final List<LiveEngineListener> listeners = new CopyOnWriteArrayList<>();

    /** Grows over all documents: the server may take a repeated version of a module for an unchanged text. */
    private final AtomicInteger documentVersion = new AtomicInteger();

    private final Object lock = new Object();

    // Everything below is guarded by the lock.
    private final LinkedHashMap<String, Task> waiting = new LinkedHashMap<>();
    private final Map<CacheKey, LiveResult> cache = new LinkedHashMap<>(16, 0.75f, true);
    private final List<Runnable> events = new ArrayList<>();
    private boolean delivering;
    private LiveEngineState state = LiveEngineState.STOPPED;
    private LiveFailure failure;
    private Session session;
    private boolean idle;
    private boolean startRequested;
    private boolean closed;

    /**
     * Creates a stopped engine.
     *
     * @param settings what to run, not {@code null}
     */
    public LiveEngine(LiveEngineSettings settings)
    {
        this(settings, DiagnosticReport::parse);
    }

    /**
     * Creates a stopped engine with another parser of the reports.
     *
     * @param settings what to run, not {@code null}
     * @param parser called on the worker thread, without the lock, not {@code null}
     */
    LiveEngine(LiveEngineSettings settings, BiFunction<JsonElement, LiveConfiguration, DiagnosticReport> parser)
    {
        this.settings = settings;
        this.parser = parser;
        this.root = settings.mirrorRoot().toAbsolutePath().normalize();
    }

    /**
     * The current state.
     *
     * @return the state, never {@code null}
     */
    public LiveEngineState state()
    {
        synchronized (lock)
        {
            return state;
        }
    }

    /**
     * The last failure.
     *
     * @return the failure, empty after a successful or a new start
     */
    public Optional<LiveFailure> failure()
    {
        synchronized (lock)
        {
            return Optional.ofNullable(failure);
        }
    }

    /**
     * Adds a listener. It is not told the current state.
     *
     * @param listener the listener, not {@code null}
     */
    public void addListener(LiveEngineListener listener)
    {
        listeners.add(listener);
    }

    /**
     * Removes a listener. A notification that is on its way may still arrive.
     *
     * @param listener the listener, not {@code null}
     */
    public void removeListener(LiveEngineListener listener)
    {
        listeners.remove(listener);
    }

    /** Starts the server in the background. Does nothing if it is running, starting or closed for good. */
    public void start()
    {
        synchronized (lock)
        {
            if (closed)
            {
                return;
            }
            if (state == LiveEngineState.STOPPING)
            {
                startRequested = true;
            }
            else if (session == null)
            {
                beginSession();
            }
        }
    }

    /** Called with the lock held. */
    private void beginSession()
    {
        idle = false;
        session = new Session();
        changeState(LiveEngineState.STARTING, null);
        session.thread.start();
    }

    /**
     * Stops the server, also while it is starting, and ends its process tree. The requests that are waiting or
     * running end with {@link LiveResult.Status#ENGINE_STOPPED}.
     *
     * @param budget the longest time to wait; with a short one the process is killed without being asked first
     */
    public void stop(Duration budget)
    {
        long deadline = System.nanoTime() + budget.toNanos();
        Session ending;
        List<Task> dropped;
        boolean wasReady;
        synchronized (lock)
        {
            wasReady = state == LiveEngineState.READY;
            idle = false;
            startRequested = false;
            ending = session;
            session = null;
            dropped = takeWaiting();
            if (ending != null)
            {
                ending.stopped = true;
                if (ending.current != null)
                {
                    dropped.add(ending.current);
                    ending.current = null;
                }
                changeState(LiveEngineState.STOPPING, null);
                lock.notifyAll();
            }
            else if (state == LiveEngineState.FAILED)
            {
                changeState(LiveEngineState.STOPPED, null);
            }
        }
        finishAll(dropped, LiveResult.Status.ENGINE_STOPPED, null);
        if (ending == null)
        {
            awaitStopped(deadline);
            return;
        }
        try
        {
            ending.end(deadline, wasReady);
        }
        finally
        {
            synchronized (lock)
            {
                changeState(LiveEngineState.STOPPED, null);
                if (startRequested)
                {
                    startRequested = false;
                    beginSession();
                }
                lock.notifyAll();
            }
        }
    }

    /**
     * Waits for a stop made by another thread.
     *
     * @param deadline the {@link System#nanoTime()} to give up at
     */
    private void awaitStopped(long deadline)
    {
        synchronized (lock)
        {
            try
            {
                boolean timeLeft = true;
                while (timeLeft && state == LiveEngineState.STOPPING)
                {
                    timeLeft = waitUntil(deadline);
                }
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Stops the engine for good. */
    @Override
    public void close()
    {
        close(CLOSE_BUDGET);
    }

    /**
     * Stops the engine for good. When another thread is stopping it already, waits for that.
     *
     * @param budget the longest time to wait, see {@link #stop(Duration)}, not {@code null}
     */
    public void close(Duration budget)
    {
        synchronized (lock)
        {
            closed = true;
        }
        stop(budget);
    }

    /**
     * Analyses a text of a module. A waiting request for the same module is replaced. Cancelling the future
     * withdraws the request.
     *
     * @param modulePath the path of the module inside the mirror, with forward slashes, not {@code null}
     * @param text the text, not {@code null}
     * @return the result; never fails, the outcome is in {@link LiveResult#status()}
     */
    public CompletableFuture<LiveResult> analyze(String modulePath, String text)
    {
        CompletableFuture<LiveResult> future = new CompletableFuture<>();
        submit(new Task(modulePath, null, text, pair -> future.complete(pair.after())), future);
        return future;
    }

    /**
     * Analyses two texts of a module one after the other, so that the caller can compare the findings. The
     * result of the old text is remembered. Otherwise as {@link #analyze(String, String)}.
     *
     * @param modulePath the path of the module inside the mirror, with forward slashes, not {@code null}
     * @param oldText the text to compare with, not {@code null}
     * @param newText the current text, not {@code null}
     * @return both results; never fails
     */
    public CompletableFuture<LivePairResult> analyzePair(String modulePath, String oldText, String newText)
    {
        CompletableFuture<LivePairResult> future = new CompletableFuture<>();
        submit(new Task(modulePath, oldText, newText, future::complete), future);
        return future;
    }

    private void submit(Task task, CompletableFuture<?> future)
    {
        future.whenComplete((result, error) ->
        {
            if (future.isCancelled())
            {
                cancel(task);
            }
        });
        if (MirrorWorkspace.resolve(root, task.modulePath).isEmpty())
        {
            finish(task, LiveResult.Status.REJECTED, null);
            return;
        }
        Task refused = null;
        LiveFailure reason;
        synchronized (lock)
        {
            reason = state == LiveEngineState.FAILED ? failure : null;
            if (session == null && !idle)
            {
                refused = task;
            }
            else
            {
                Task replaced = waiting.put(task.modulePath, task);
                if (replaced != null)
                {
                    finish(replaced, LiveResult.Status.SUPERSEDED, null);
                }
                if (session == null)
                {
                    beginSession();
                }
                lock.notifyAll();
            }
        }
        if (refused != null)
        {
            finish(refused, reason != null ? LiveResult.Status.ENGINE_FAILED : LiveResult.Status.ENGINE_STOPPED,
                reason);
        }
    }

    private void cancel(Task task)
    {
        CompletableFuture<JsonElement> request;
        synchronized (lock)
        {
            task.cancelled = true;
            waiting.remove(task.modulePath, task);
            request = task.request;
        }
        if (request != null)
        {
            request.cancel(true);
        }
    }

    /**
     * Called with the lock held.
     *
     * @return the waiting requests, which are not waiting any more
     */
    private List<Task> takeWaiting()
    {
        List<Task> tasks = new ArrayList<>(waiting.values());
        waiting.clear();
        return tasks;
    }

    private void finishAll(List<Task> tasks, LiveResult.Status status, LiveFailure reason)
    {
        tasks.forEach(task -> finish(task, status, reason));
    }

    private void finish(Task task, LiveResult.Status status, LiveFailure reason)
    {
        LiveResult result = result(task, status, List.of(), EMPTY, reason);
        finish(task, new LivePairResult(result, result));
    }

    /**
     * Delivers a result on a thread of its own, because the code that waits for it is foreign.
     *
     * @param task the request, not {@code null}
     * @param result its result, not {@code null}
     */
    private static void finish(Task task, LivePairResult result)
    {
        Thread.ofVirtual().name("sonarq-live-result").start(() -> task.completion.accept(result)); //$NON-NLS-1$
    }

    private LiveResult result(Task task, LiveResult.Status status, List<LiveDiagnostic> diagnostics, String version,
        LiveFailure reason)
    {
        LiveConfiguration configuration = settings.configuration();
        return new LiveResult(task.modulePath, status, diagnostics, configuration.evaluatedRules(), version,
            configuration.fingerprint(), reason);
    }

    /**
     * Called with the lock held, so that the notifications are queued in the order of the changes.
     *
     * @param newState the new state, not {@code null}
     * @param newFailure the failure that belongs to it, or {@code null}
     */
    private void changeState(LiveEngineState newState, LiveFailure newFailure)
    {
        state = newState;
        failure = newFailure;
        events.add(() -> listeners.forEach(listener -> notify(listener, newState, newFailure)));
        if (!delivering)
        {
            delivering = true;
            Thread.ofVirtual().name("sonarq-live-events").start(this::deliverEvents); //$NON-NLS-1$
        }
    }

    private void deliverEvents()
    {
        while (true)
        {
            Runnable event;
            synchronized (lock)
            {
                if (events.isEmpty())
                {
                    delivering = false;
                    return;
                }
                event = events.removeFirst();
            }
            event.run();
        }
    }

    private static void notify(LiveEngineListener listener, LiveEngineState newState, LiveFailure newFailure)
    {
        try
        {
            listener.stateChanged(newState, Optional.ofNullable(newFailure));
        }
        catch (RuntimeException e)
        {
            Platform.getLog(LiveEngine.class).error("A listener of the live engine failed", e); //$NON-NLS-1$
        }
    }

    /**
     * Waits for a change of the guarded state. Called with the lock held. The time left is read once: between two
     * readings it may run out, and a wait of zero lasts for ever.
     *
     * @param deadline the {@link System#nanoTime()} to wake up at
     * @return {@code false}, without waiting, if the deadline has passed
     * @throws InterruptedException if the calling thread is interrupted
     */
    private boolean waitUntil(long deadline) throws InterruptedException
    {
        long left = deadline - System.nanoTime();
        if (left <= 0L)
        {
            return false;
        }
        // Rounded up, so that a part of a millisecond is not a wait of zero.
        lock.wait(TimeUnit.NANOSECONDS.toMillis(left) + 1L);
        return true;
    }

    /** One request. */
    private static final class Task
    {
        private final String modulePath;
        private final String oldText;
        private final String newText;
        private final Consumer<LivePairResult> completion;

        /** Guarded by the engine lock. */
        private boolean cancelled;

        /** The request to the server that is running now; guarded by the engine lock. */
        private CompletableFuture<JsonElement> request;

        Task(String modulePath, String oldText, String newText, Consumer<LivePairResult> completion)
        {
            this.modulePath = modulePath;
            this.oldText = oldText;
            this.newText = newText;
            this.completion = completion;
        }
    }

    /**
     * What a remembered result depends on.
     *
     * @param modulePath the module
     * @param textHash the hash of the text
     * @param configurationFingerprint the rules and parameters
     * @param engineVersion the version of the server
     */
    private record CacheKey(String modulePath, String textHash, String configurationFingerprint,
        String engineVersion)
    {
    }

    /** Ends the work with a server process because of a failure. */
    private static final class EngineFailureException extends Exception
    {
        private static final long serialVersionUID = 1L;

        private final transient LiveFailure failure;
        private final boolean restartable;

        EngineFailureException(LiveFailure failure, boolean restartable)
        {
            super(failure.detail());
            this.failure = failure;
            this.restartable = restartable;
        }
    }

    /** What the worker has to do next. */
    private enum Next
    {
        /** Handle the current request. */
        REQUEST,

        /** Wait until the workspace is read. */
        LOADING,

        /** End the idle server. */
        IDLE
    }

    /** Ends the work of a session after {@link LiveEngine#stop(Duration)}. */
    private static final class StoppedException extends Exception
    {
        private static final long serialVersionUID = 1L;
    }

    /** The time from a start to the next stop: one worker thread and, one after another, its server processes. */
    private final class Session
    {
        private final Thread thread = new Thread(this::run, "sonarq-live-engine"); //$NON-NLS-1$

        // Guarded by the engine lock.

        /** Set when the engine has given up this session, which must not touch the engine state after that. */
        private boolean stopped;
        private ServerProcess server;

        /** The request being handled. Whoever takes it from here under the lock has to complete it. */
        private Task current;
        private ReadinessTracker readiness;

        /** Set by the worker; cleared by the reader of the connection when the workspace is read late. */
        private boolean ready;
        private int lateLoads;

        // Used by the worker thread only.
        private long readySince;
        private String version = EMPTY;

        Session()
        {
            thread.setDaemon(true);
        }

        /**
         * Ends the process and waits for the worker.
         *
         * @param deadline the {@link System#nanoTime()} to give up at
         * @param polite whether to ask the server to end by itself; useless while it is starting
         */
        private void end(long deadline, boolean polite)
        {
            ServerProcess process;
            synchronized (lock)
            {
                process = server;
            }
            if (process != null)
            {
                process.stop(Duration.ofNanos(Math.max(0L, deadline - System.nanoTime())), polite);
            }
            try
            {
                thread.join(Duration.ofNanos(Math.max(0L, deadline - System.nanoTime())));
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        }

        private void run()
        {
            int failures = 0;
            boolean running = true;
            while (running)
            {
                EngineFailureException problem = runServer();
                if (problem == null)
                {
                    failures = 0;
                    running = continueAfterIdle();
                }
                else
                {
                    if (isReady() && System.nanoTime() - readySince >= settings.timings().stable().toNanos())
                    {
                        failures = 0;
                    }
                    running = continueAfterFailure(problem, failures);
                    failures++;
                }
            }
        }

        /**
         * Works with one server process from its start to its end.
         *
         * @return the failure, or {@code null} after an idle stop or a stop from outside
         */
        private EngineFailureException runServer()
        {
            try
            {
                launch();
                long deadline = System.nanoTime() + settings.timings().start().toNanos();
                initialize();
                awaitWorkspace(deadline);
                while (!serve())
                {
                    awaitWorkspace(System.nanoTime() + settings.timings().start().toNanos());
                }
                server.stop(IDLE_STOP_BUDGET, true);
                return null;
            }
            catch (StoppedException e)
            {
                // The process is left to stop(), which may be waiting for it to end by itself.
                return null;
            }
            catch (EngineFailureException e)
            {
                killServer();
                return e;
            }
            catch (LspClosedException e)
            {
                return explain(e);
            }
            catch (InterruptedException | RuntimeException | Error e)
            {
                // Errors too: without the worker nobody would complete the requests or change the state.
                killServer();
                return new EngineFailureException(
                    new LiveFailure(LiveFailure.Reason.CRASHED, null, e.toString()), false);
            }
        }

        private EngineFailureException explain(LspClosedException end)
        {
            try
            {
                if (isStopped())
                {
                    return null;
                }
                LiveFailure cause = server.explain(end);
                // The same workspace needs the same memory again; a single module may have been the exception.
                boolean restartable = isReady() || cause.reason() != LiveFailure.Reason.OUT_OF_MEMORY;
                return new EngineFailureException(cause, restartable);
            }
            catch (InterruptedException e)
            {
                return new EngineFailureException(
                    new LiveFailure(LiveFailure.Reason.CRASHED, null, end.toString()), false);
            }
            finally
            {
                killServer();
            }
        }

        private void killServer()
        {
            if (server != null)
            {
                server.kill();
            }
        }

        private boolean isStopped()
        {
            synchronized (lock)
            {
                return stopped;
            }
        }

        private boolean isReady()
        {
            synchronized (lock)
            {
                return ready;
            }
        }

        /**
         * Called with the lock held.
         *
         * @throws StoppedException if the session was given up
         */
        private void checkStopped() throws StoppedException
        {
            if (stopped)
            {
                throw new StoppedException();
            }
        }

        private boolean continueAfterIdle()
        {
            synchronized (lock)
            {
                if (stopped)
                {
                    return false;
                }
                if (startRequested || !waiting.isEmpty())
                {
                    startRequested = false;
                    changeState(LiveEngineState.STARTING, null);
                    return true;
                }
                session = null;
                idle = true;
                changeState(LiveEngineState.STOPPED, null);
                return false;
            }
        }

        private boolean continueAfterFailure(EngineFailureException problem, int earlierFailures)
        {
            List<Task> dropped = new ArrayList<>();
            boolean restart;
            synchronized (lock)
            {
                if (stopped)
                {
                    return false;
                }
                if (current != null)
                {
                    // Not repeated: this text may be what the server cannot stand.
                    dropped.add(current);
                    current = null;
                }
                restart = problem.restartable && earlierFailures < settings.timings().restartPauses().size();
                if (restart)
                {
                    changeState(LiveEngineState.STARTING, problem.failure);
                }
                else
                {
                    session = null;
                    dropped.addAll(takeWaiting());
                    changeState(LiveEngineState.FAILED, problem.failure);
                }
            }
            finishAll(dropped, LiveResult.Status.ENGINE_FAILED, problem.failure);
            return restart && pause(settings.timings().restartPauses().get(earlierFailures));
        }

        /**
         * Waits before a restart.
         *
         * @param length the length of the pause, not {@code null}
         * @return {@code false} if the session was given up meanwhile
         */
        private boolean pause(Duration length)
        {
            long deadline = System.nanoTime() + length.toNanos();
            synchronized (lock)
            {
                try
                {
                    boolean timeLeft = true;
                    while (timeLeft && !stopped)
                    {
                        timeLeft = waitUntil(deadline);
                    }
                }
                catch (InterruptedException e)
                {
                    // Nobody interrupts this thread; the pause is only shorter.
                }
                return !stopped;
            }
        }

        private void launch() throws EngineFailureException, StoppedException
        {
            synchronized (lock)
            {
                ready = false;
                lateLoads = 0;
                checkStopped();
                server = null;
                readiness = new ReadinessTracker(settings.timings().settle(), settings.timings().silence(),
                    System.nanoTime());
            }
            ServerProcess process;
            try
            {
                process = ServerProcess.launch(settings, new Listener(this, readiness));
            }
            catch (IOException e)
            {
                throw new EngineFailureException(
                    new LiveFailure(LiveFailure.Reason.LAUNCH_FAILED, null, e.toString()), false);
            }
            synchronized (lock)
            {
                server = process;
            }
            if (isStopped())
            {
                // The stop may have come before there was a process to end.
                process.kill();
                throw new StoppedException();
            }
            process.start();
        }

        private void initialize() throws EngineFailureException, LspClosedException, InterruptedException
        {
            Duration limit = settings.timings().start();
            LspConnection connection = server.connection();
            try
            {
                JsonElement answer = connection.request("initialize", initializeParams(), limit).get(); //$NON-NLS-1$
                version = serverVersion(answer);
            }
            catch (ExecutionException e)
            {
                if (e.getCause() instanceof LspClosedException end)
                {
                    throw end;
                }
                throw new EngineFailureException(new LiveFailure(e.getCause() instanceof TimeoutException
                    ? LiveFailure.Reason.START_TIMEOUT : LiveFailure.Reason.INITIALIZE_REJECTED, null,
                    e.getCause() + "\n" + server.output()), false); //$NON-NLS-1$
            }
            synchronized (lock)
            {
                readiness.activity(System.nanoTime());
            }
            connection.sendNotification("initialized", new JsonObject()); //$NON-NLS-1$
            server.rememberDescendants();
        }

        /**
         * Waits until the server has read the workspace, and makes the engine ready.
         *
         * @param deadline the {@link System#nanoTime()} to give up at
         */
        private void awaitWorkspace(long deadline)
            throws EngineFailureException, StoppedException, LspClosedException, InterruptedException
        {
            LspConnection connection = server.connection();
            synchronized (lock)
            {
                long remaining = readiness.remainingNanos(System.nanoTime());
                while (remaining > 0L)
                {
                    checkStopped();
                    checkOpen(connection);
                    long now = System.nanoTime();
                    long left = deadline - now;
                    if (left <= 0L)
                    {
                        throw new EngineFailureException(
                            new LiveFailure(LiveFailure.Reason.START_TIMEOUT, null, server.output()), false);
                    }
                    waitUntil(now + Math.min(remaining, left));
                    remaining = readiness.remainingNanos(System.nanoTime());
                }
                checkStopped();
                checkOpen(connection);
                ready = true;
                readySince = System.nanoTime();
                // Another process may have read another state of the mirror.
                cache.clear();
                changeState(LiveEngineState.READY, null);
            }
            server.rememberDescendants();
        }

        /**
         * Takes readiness back if the server has only now begun to read the workspace. Called by the reader of the
         * connection, with the lock held, after a progress message.
         *
         * @param source the tracker the message was recorded in, not {@code null}
         * @return the request to the server that has become useless, or {@code null}
         */
        private CompletableFuture<JsonElement> reconsider(ReadinessTracker source)
        {
            if (stopped || source != readiness || state != LiveEngineState.READY || !source.refuted()
                || lateLoads >= MAX_LATE_LOADS)
            {
                return null;
            }
            lateLoads++;
            ready = false;
            cache.clear();
            changeState(LiveEngineState.STARTING, null);
            return current != null ? current.request : null;
        }

        private void checkOpen(LspConnection connection) throws LspClosedException
        {
            LspClosedException end = connection.closed();
            if (end != null)
            {
                throw end;
            }
        }

        private JsonObject initializeParams()
        {
            String uri = root.toUri().toString();
            uri = uri.endsWith("/") ? uri.substring(0, uri.length() - 1) : uri; //$NON-NLS-1$
            JsonObject folder = new JsonObject();
            folder.addProperty(URI, uri);
            folder.addProperty("name", "mirror"); //$NON-NLS-1$ //$NON-NLS-2$
            JsonArray folders = new JsonArray();
            folders.add(folder);

            JsonObject window = new JsonObject();
            window.addProperty("workDoneProgress", Boolean.TRUE); //$NON-NLS-1$
            // Tells the server not to publish diagnostics by itself.
            JsonObject document = new JsonObject();
            document.add("diagnostic", new JsonObject()); //$NON-NLS-1$
            JsonObject refresh = new JsonObject();
            refresh.addProperty("refreshSupport", Boolean.TRUE); //$NON-NLS-1$
            JsonObject workspace = new JsonObject();
            workspace.add("diagnostics", refresh); //$NON-NLS-1$
            workspace.addProperty("configuration", Boolean.TRUE); //$NON-NLS-1$
            workspace.addProperty("workspaceFolders", Boolean.TRUE); //$NON-NLS-1$
            JsonObject capabilities = new JsonObject();
            capabilities.add("window", window); //$NON-NLS-1$
            capabilities.add(TEXT_DOCUMENT, document);
            capabilities.add("workspace", workspace); //$NON-NLS-1$

            JsonObject params = new JsonObject();
            // The server ends by itself when this process is gone.
            params.addProperty("processId", Long.valueOf(ProcessHandle.current().pid())); //$NON-NLS-1$
            params.addProperty("rootUri", uri); //$NON-NLS-1$
            params.add("workspaceFolders", folders); //$NON-NLS-1$
            params.add("capabilities", capabilities); //$NON-NLS-1$
            return params;
        }

        private static String serverVersion(JsonElement answer)
        {
            if (answer.isJsonObject()
                && answer.getAsJsonObject().get("serverInfo") instanceof JsonObject info //$NON-NLS-1$
                && info.get(VERSION) != null && info.get(VERSION).isJsonPrimitive())
            {
                return info.get(VERSION).getAsString();
            }
            return EMPTY;
        }

        /**
         * Handles the requests until there have been none for the idle time or the server begins to read the
         * workspace.
         *
         * @return {@code true} if the engine is idle; its state is then {@link LiveEngineState#STOPPING}
         */
        private boolean serve()
            throws EngineFailureException, StoppedException, LspClosedException, InterruptedException
        {
            Next next = next();
            while (next == Next.REQUEST)
            {
                LivePairResult result = null;
                try
                {
                    result = analyze(current());
                }
                catch (CancellationException e)
                {
                    // Withdrawn by the caller, or to be repeated when the workspace is read.
                }
                complete(result);
                next = next();
            }
            return next == Next.IDLE;
        }

        /**
         * Waits for a request and makes it the current one.
         *
         * @return what to do, never {@code null}
         */
        private Next next() throws StoppedException, LspClosedException, InterruptedException
        {
            long deadline = System.nanoTime() + settings.timings().idle().toNanos();
            synchronized (lock)
            {
                while (true)
                {
                    checkStopped();
                    // Checked before a request is taken, so that it waits for the restarted server.
                    checkOpen(server.connection());
                    if (!ready)
                    {
                        return Next.LOADING;
                    }
                    if (!waiting.isEmpty())
                    {
                        current = waiting.pollFirstEntry().getValue();
                        return Next.REQUEST;
                    }
                    if (!waitUntil(deadline))
                    {
                        changeState(LiveEngineState.STOPPING, null);
                        return Next.IDLE;
                    }
                }
            }
        }

        private Task current() throws StoppedException
        {
            synchronized (lock)
            {
                checkStopped();
                return current;
            }
        }

        /**
         * Ends the work on the current request: delivers its result, or puts it back if the workspace was not read
         * after all.
         *
         * @param result the result, or {@code null} if the analysis was broken off
         * @throws StoppedException if the session was given up, and the request was completed with it
         */
        private void complete(LivePairResult result) throws StoppedException
        {
            synchronized (lock)
            {
                checkStopped();
                Task task = current;
                current = null;
                task.request = null;
                if (task.cancelled)
                {
                    return;
                }
                if (ready)
                {
                    finish(task, result);
                }
                else if (waiting.containsKey(task.modulePath))
                {
                    finish(task, LiveResult.Status.SUPERSEDED, null);
                }
                else
                {
                    waiting.putFirst(task.modulePath, task);
                }
            }
        }

        private LivePairResult analyze(Task task)
            throws EngineFailureException, StoppedException, LspClosedException, InterruptedException
        {
            Document document = new Document(server.connection(), root.resolve(task.modulePath).normalize());
            try
            {
                LiveResult before = null;
                if (task.oldText != null)
                {
                    before = analyzeOld(task, document);
                    if (task.oldText.equals(task.newText))
                    {
                        return new LivePairResult(before, before);
                    }
                }
                document.show(task.newText);
                LiveResult after = pull(task, document);
                return new LivePairResult(before != null ? before : after, after);
            }
            finally
            {
                document.close();
            }
        }

        private LiveResult analyzeOld(Task task, Document document)
            throws EngineFailureException, StoppedException, LspClosedException, InterruptedException
        {
            CacheKey key = new CacheKey(task.modulePath, LiveConfiguration.sha256(task.oldText),
                settings.configuration().fingerprint(), version);
            synchronized (lock)
            {
                LiveResult known = cache.get(key);
                if (known != null)
                {
                    return known;
                }
            }
            document.show(task.oldText);
            LiveResult result = pull(task, document);
            if (result.analysed())
            {
                synchronized (lock)
                {
                    checkValid(task);
                    cache.put(key, result);
                    if (cache.size() > MAX_CACHED_RESULTS)
                    {
                        cache.remove(cache.keySet().iterator().next());
                    }
                }
            }
            return result;
        }

        /**
         * Makes sure that the work on a request still makes sense. Called with the lock held.
         *
         * @param task the current request, not {@code null}
         * @throws StoppedException if the session was given up
         * @throws CancellationException if the request was withdrawn or the workspace is only now being read
         */
        private void checkValid(Task task) throws StoppedException
        {
            checkStopped();
            if (task.cancelled || !ready)
            {
                throw new CancellationException();
            }
        }

        private LiveResult pull(Task task, Document document)
            throws EngineFailureException, StoppedException, LspClosedException, InterruptedException
        {
            CompletableFuture<JsonElement> request;
            synchronized (lock)
            {
                checkValid(task);
                request = document.requestDiagnostics(settings.timings().request());
                task.request = request;
            }
            try
            {
                DiagnosticReport report = parser.apply(request.get(), settings.configuration());
                return result(task,
                    report.parseError() ? LiveResult.Status.PARSE_ERROR : LiveResult.Status.COMPLETE,
                    report.diagnostics(), version, null);
            }
            catch (JsonParseException e)
            {
                return result(task, LiveResult.Status.REJECTED, List.of(), version, null);
            }
            catch (ExecutionException e)
            {
                if (e.getCause() instanceof LspClosedException end)
                {
                    throw end;
                }
                if (e.getCause() instanceof TimeoutException)
                {
                    // The server keeps the module locked while it computes, so later requests would hang too.
                    throw new EngineFailureException(
                        new LiveFailure(LiveFailure.Reason.REQUEST_TIMEOUT, null, task.modulePath), true);
                }
                return result(task, LiveResult.Status.REJECTED, List.of(), version, null);
            }
        }
    }

    /** A module as the server sees it; its text exists only in the messages. */
    private final class Document
    {
        private final LspConnection connection;
        private final String uri;
        private boolean open;

        Document(LspConnection connection, Path file)
        {
            this.connection = connection;
            this.uri = file.toUri().toString();
        }

        /**
         * Opens the module with a text or replaces its text.
         *
         * @param text the whole text, not {@code null}
         */
        void show(String text)
        {
            Integer version = Integer.valueOf(documentVersion.incrementAndGet());
            JsonObject document = new JsonObject();
            document.addProperty(URI, uri);
            document.addProperty(VERSION, version);
            JsonObject params = new JsonObject();
            params.add(TEXT_DOCUMENT, document);
            if (open)
            {
                JsonObject change = new JsonObject();
                change.addProperty(TEXT, text);
                JsonArray changes = new JsonArray();
                changes.add(change);
                params.add("contentChanges", changes); //$NON-NLS-1$
                connection.sendNotification("textDocument/didChange", params); //$NON-NLS-1$
            }
            else
            {
                open = true;
                document.addProperty("languageId", "bsl"); //$NON-NLS-1$ //$NON-NLS-2$
                document.addProperty(TEXT, text);
                connection.sendNotification("textDocument/didOpen", params); //$NON-NLS-1$
            }
        }

        CompletableFuture<JsonElement> requestDiagnostics(Duration limit)
        {
            return connection.request("textDocument/diagnostic", reference(), limit); //$NON-NLS-1$
        }

        void close()
        {
            if (open)
            {
                connection.sendNotification("textDocument/didClose", reference()); //$NON-NLS-1$
            }
        }

        private JsonObject reference()
        {
            JsonObject document = new JsonObject();
            document.addProperty(URI, uri);
            JsonObject params = new JsonObject();
            params.add(TEXT_DOCUMENT, document);
            return params;
        }
    }

    /** Passes what the server sends to the worker thread. */
    private final class Listener implements LspListener
    {
        private static final String TOKEN = "token"; //$NON-NLS-1$

        private final Session owner;
        private final ReadinessTracker readiness;

        Listener(Session owner, ReadinessTracker readiness)
        {
            this.owner = owner;
            this.readiness = readiness;
        }

        @Override
        public void progressCreated(JsonElement token)
        {
            note(() -> readiness.created(token.toString(), System.nanoTime()));
        }

        @Override
        public void notificationReceived(String method, JsonObject params)
        {
            if ("$/progress".equals(method) && params.get(TOKEN) != null //$NON-NLS-1$
                && params.get("value") instanceof JsonObject value //$NON-NLS-1$
                && value.get("kind") != null) //$NON-NLS-1$
            {
                String kind = value.get("kind").getAsString(); //$NON-NLS-1$
                note(() -> readiness.progress(params.get(TOKEN).toString(), kind, System.nanoTime()));
            }
        }

        private void note(Runnable progress)
        {
            CompletableFuture<JsonElement> useless;
            synchronized (lock)
            {
                progress.run();
                useless = owner.reconsider(readiness);
                lock.notifyAll();
            }
            if (useless != null)
            {
                useless.cancel(true);
            }
        }

        @Override
        public void connectionClosed()
        {
            synchronized (lock)
            {
                lock.notifyAll();
            }
        }
    }
}
