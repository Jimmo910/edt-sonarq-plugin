/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Knows the processes of the language server the plug-in has started, so that the files of a running one are neither
 * updated nor deleted. It never ends a process.
 */
public final class RunningEngines
{
    private static final Map<Process, Path> RUNNING = new ConcurrentHashMap<>();

    private RunningEngines()
    {
    }

    /**
     * Remembers a process until it ends.
     *
     * @param executable the launcher it was started from, not {@code null}
     * @param process the process, not {@code null}
     */
    public static void add(Path executable, Process process)
    {
        RUNNING.put(process, executable);
        process.onExit().thenRun(() -> RUNNING.remove(process));
    }

    /**
     * @param folder the folder of an installed engine, not {@code null}
     * @return the launcher of a process that runs from this folder, empty when there is none
     */
    static Optional<Path> findIn(Path folder)
    {
        return in(folder).map(Map.Entry::getValue).findFirst();
    }

    /**
     * Waits for the end of the processes that run from a folder now.
     *
     * @param folder the folder, not {@code null}
     * @param budget the longest time to wait, not {@code null}
     * @return whether all of them have ended
     * @throws InterruptedException if the calling thread is interrupted
     */
    static boolean awaitEnd(Path folder, Duration budget) throws InterruptedException
    {
        long deadline = System.nanoTime() + budget.toNanos();
        for (Process process : in(folder).map(Map.Entry::getKey).toList())
        {
            if (!process.waitFor(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS))
            {
                return false;
            }
        }
        return true;
    }

    private static Stream<Map.Entry<Process, Path>> in(Path folder)
    {
        Path root = folder.toAbsolutePath().normalize();
        return RUNNING.entrySet().stream().filter(entry -> entry.getKey().isAlive()
            && entry.getValue().toAbsolutePath().normalize().startsWith(root));
    }
}
