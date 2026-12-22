/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The threads of all sessions. They end after a minute without work. The sessions limit themselves how much they run
 * at once, so the pool has no limit of its own.
 */
public final class SessionThreads implements SessionScheduler
{
    private final ExecutorService pool = Executors.newCachedThreadPool(factory("sonarq-session-")); //$NON-NLS-1$

    private final ScheduledThreadPoolExecutor timer =
        new ScheduledThreadPoolExecutor(1, factory("sonarq-session-timer-")); //$NON-NLS-1$

    /** Creates the threads on demand. */
    public SessionThreads()
    {
        timer.setRemoveOnCancelPolicy(true);
        timer.setKeepAliveTime(1, TimeUnit.MINUTES);
        timer.allowCoreThreadTimeOut(true);
    }

    private static ThreadFactory factory(String prefix)
    {
        AtomicInteger number = new AtomicInteger();
        return task ->
        {
            Thread thread = new Thread(task, prefix + number.incrementAndGet());
            thread.setDaemon(true);
            // The work must not compete with the editor.
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        };
    }

    @Override
    public long now()
    {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
    }

    @Override
    public void execute(Runnable task)
    {
        try
        {
            pool.execute(task);
        }
        catch (RejectedExecutionException e)
        {
            // Closed: the plug-in stops, and nobody waits for the result.
        }
    }

    @Override
    public Timer schedule(Runnable task, long delayMillis)
    {
        try
        {
            Future<?> waiting = timer.schedule(() -> execute(task), delayMillis, TimeUnit.MILLISECONDS);
            return () -> waiting.cancel(false);
        }
        catch (RejectedExecutionException e)
        {
            return () ->
            {
                // Closed: the task will not run anyway.
            };
        }
    }

    /**
     * Interrupts what still runs and waits for the threads to end.
     *
     * @param budget the longest time to wait, not {@code null}
     * @return whether all threads ended in time
     */
    public boolean close(Duration budget)
    {
        long deadline = System.nanoTime() + budget.toNanos();
        timer.shutdownNow();
        pool.shutdownNow();
        try
        {
            return pool.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)
                && timer.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
