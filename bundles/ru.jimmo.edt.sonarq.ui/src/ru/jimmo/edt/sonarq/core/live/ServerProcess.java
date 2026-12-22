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
import java.util.concurrent.TimeUnit;

/** One process of the language server together with the connection to it. */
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

    private ServerProcess(Process process, LspListener listener)
    {
        this.process = process;
        String name = Long.toString(process.pid());
        this.stderr = new StderrTail(process.getErrorStream(), name);
        this.connection = new LspConnection(process.getInputStream(), process.getOutputStream(), listener,
            LspConnection.DEFAULT_MAX_MESSAGE_BYTES, name);
    }

    /**
     * Creates the process. The connection is not started yet.
     *
     * @param settings what to run, not {@code null}
     * @param listener receives the notifications of the server, not {@code null}
     * @return the running process, never {@code null}
     * @throws IOException if the process cannot be created
     */
    static ServerProcess launch(LiveEngineSettings settings, LspListener listener) throws IOException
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
        return new ServerProcess(builder.start(), listener);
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
        // Taken while the parent is alive: the children of an ended process are not known any more.
        List<ProcessHandle> children = process.descendants().toList();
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
        kill(children);
        try
        {
            process.waitFor(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /** Kills the process and everything it has started, without waiting. */
    void kill()
    {
        kill(process.descendants().toList());
    }

    private void kill(List<ProcessHandle> children)
    {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        children.forEach(ProcessHandle::destroyForcibly);
        connection.close();
    }
}
