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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Stream;

import ru.jimmo.edt.sonarq.core.localanalysis.RunningEngines;

/**
 * One process of the language server together with the connection to it.
 *
 * <p>The process may be a launcher that runs the server as its child. The system forgets whose child a process is
 * when the parent ends, so the descendants are remembered while the launcher is alive, see
 * {@link #rememberDescendants()}.
 */
final class ServerProcess
{
    private static final String JAVA_OPTIONS = "_JAVA_OPTIONS"; //$NON-NLS-1$

    /** The exit code of a Java process ended by {@code -XX:+ExitOnOutOfMemoryError}. */
    private static final int OUT_OF_MEMORY_EXIT = 3;

    private static final long EXIT_WAIT_MILLIS = 2000L;
    private static final long STDERR_WAIT_MILLIS = 500L;
    private static final long MAX_POLITE_MILLIS = 2000L;

    /** With less time than this the server is not asked to end by itself. */
    private static final long MIN_POLITE_BUDGET_MILLIS = 1000L;

    private final Process process;
    private final LspConnection connection;
    private final StderrTail stderr;
    private final Function<Process, Stream<ProcessHandle>> enumeration;

    /** Everything the process is known to have started. A handle never means a later process with the same id. */
    private final Set<ProcessHandle> descendants = ConcurrentHashMap.newKeySet();

    private ServerProcess(Process process, LspListener listener,
        Function<Process, Stream<ProcessHandle>> enumeration)
    {
        this.process = process;
        this.enumeration = enumeration;
        String name = Long.toString(process.pid());
        this.stderr = new StderrTail(process.getErrorStream(), name);
        this.connection = new LspConnection(process.getInputStream(), process.getOutputStream(), listener,
            LspConnection.DEFAULT_MAX_MESSAGE_BYTES, name);
    }

    /**
     * Creates the process. The conversation begins with {@link #start()}.
     *
     * @param settings what to run, not {@code null}
     * @param listener receives the notifications of the server, not {@code null}
     * @return the running process, never {@code null}
     * @throws IOException if the process cannot be created
     */
    static ServerProcess launch(LiveEngineSettings settings, LspListener listener) throws IOException
    {
        return launch(settings, listener, Process::descendants);
    }

    /**
     * As {@link #launch(LiveEngineSettings, LspListener)}, with another way to find the descendants.
     *
     * @param settings what to run, not {@code null}
     * @param listener receives the notifications of the server, not {@code null}
     * @param enumeration finds the running descendants of a process; may fail, not {@code null}
     * @return the running process, never {@code null}
     * @throws IOException if the process cannot be created
     */
    static ServerProcess launch(LiveEngineSettings settings, LspListener listener,
        Function<Process, Stream<ProcessHandle>> enumeration) throws IOException
    {
        Path configuration = settings.configurationFile().toAbsolutePath();
        List<String> command = new ArrayList<>(settings.command());
        command.addAll(List.of("lsp", "-c", configuration.toString())); //$NON-NLS-1$ //$NON-NLS-2$
        ProcessBuilder builder = new ProcessBuilder(command);
        Map<String, String> environment = builder.environment();
        // In LSP mode "-c" sets the language and other global options only. The diagnostics of a workspace come
        // from the first file found by the property app.configuration.path, whose default is
        // .bsl-language-server.json in the working directory. Both are pointed at the same file.
        environment.put("APP_CONFIGURATION_PATH", configuration.toString()); //$NON-NLS-1$
        builder.directory(configuration.getParent().toFile());
        // The variable reaches the Java runtime inside a native launcher too, and its last option wins.
        String inherited = environment.getOrDefault(JAVA_OPTIONS, "").strip(); //$NON-NLS-1$
        environment.put(JAVA_OPTIONS,
            (inherited + " -Xmx" + settings.maxHeapMb() + "m -XX:+ExitOnOutOfMemoryError") //$NON-NLS-1$ //$NON-NLS-2$
                .strip());
        Process process = builder.start();
        RunningEngines.add(Path.of(settings.command().getFirst()), process);
        return new ServerProcess(process, listener, enumeration);
    }

    /** Starts the connection and the watch over the process. */
    void start()
    {
        connection.start();
        rememberDescendants();
        process.onExit().thenRun(
            () -> Thread.ofVirtual().name("sonarq-lsp-exit").start(this::endAfterExit)); //$NON-NLS-1$
    }

    /**
     * Ends what the process has left behind. A child that has inherited its streams would keep the connection open
     * although nobody can be relied on to answer.
     */
    private void endAfterExit()
    {
        killDescendants();
        try
        {
            // The last output is read first: it may explain the exit.
            connection.awaitThreads(EXIT_WAIT_MILLIS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
        connection.close();
    }

    /**
     * Remembers the processes started so far, to end them even if this one is gone by then. The system may refuse
     * to list processes; those are then not remembered.
     */
    void rememberDescendants()
    {
        try (Stream<ProcessHandle> found = enumeration.apply(process))
        {
            found.forEach(descendants::add);
        }
        catch (RuntimeException e)
        {
            // Ending the process itself must not depend on this.
        }
    }

    LspConnection connection()
    {
        return connection;
    }

    /**
     * Explains why the connection has ended by itself. Waits briefly for the end of the process.
     *
     * @param end the end of the connection, not {@code null}
     * @return the failure, never {@code null}
     * @throws InterruptedException if the calling thread is interrupted
     */
    LiveFailure explain(LspClosedException end) throws InterruptedException
    {
        Integer exitCode = process.waitFor(EXIT_WAIT_MILLIS, TimeUnit.MILLISECONDS)
            ? Integer.valueOf(process.exitValue()) : null;
        if (exitCode != null)
        {
            stderr.await(STDERR_WAIT_MILLIS);
        }
        LiveFailure.Reason reason = LiveFailure.Reason.CRASHED;
        if (stderr.outOfMemory() || connection.noise().contains(StderrTail.OUT_OF_MEMORY)
            || (exitCode != null && exitCode.intValue() == OUT_OF_MEMORY_EXIT))
        {
            reason = LiveFailure.Reason.OUT_OF_MEMORY;
        }
        else if (end.reason() == LspClosedException.Reason.PROTOCOL_ERROR)
        {
            reason = LiveFailure.Reason.PROTOCOL_ERROR;
        }
        return new LiveFailure(reason, exitCode, end.getMessage() + '\n' + output());
    }

    /**
     * The last text the server printed outside the protocol.
     *
     * @return the text, never {@code null}
     */
    String output()
    {
        return connection.noise() + stderr.text();
    }

    /**
     * Ends the process and everything it has started. If time allows, the server is asked first, so that it can
     * close its caches; what is left is killed.
     *
     * @param budget the longest time to spend; the kill is issued even when it is zero
     * @param polite whether to ask the server first
     */
    void stop(Duration budget, boolean polite)
    {
        long deadline = System.nanoTime() + budget.toNanos();
        rememberDescendants();
        try
        {
            if (polite && budget.toMillis() >= MIN_POLITE_BUDGET_MILLIS
                && connection.closed() == null)
            {
                connection.request("shutdown", null, budget); //$NON-NLS-1$
                connection.sendNotification("exit", null); //$NON-NLS-1$
                process.waitFor(Math.min(MAX_POLITE_MILLIS, budget.toMillis() / 2), TimeUnit.MILLISECONDS);
            }
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
        finally
        {
            kill();
        }
        try
        {
            process.waitFor(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Kills the process and everything it is known to have started, without waiting, and ends the connection. The
     * connection goes first: its reader would take the end of the killed process for a failure of the server.
     */
    void kill()
    {
        connection.close();
        rememberDescendants();
        try
        {
            process.destroyForcibly();
        }
        finally
        {
            killDescendants();
        }
    }

    private void killDescendants()
    {
        for (ProcessHandle descendant : descendants)
        {
            try
            {
                descendant.destroyForcibly();
            }
            catch (RuntimeException e)
            {
                // The others still have to be ended.
            }
        }
    }
}
