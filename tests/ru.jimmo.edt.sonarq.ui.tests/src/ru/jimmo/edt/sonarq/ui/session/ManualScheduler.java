/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

/** Runs everything in the thread of the test, when the test says so, with a clock that only the test moves. */
public final class ManualScheduler implements SessionScheduler
{
    private static final int TOO_MANY = 100_000;

    private final Deque<Runnable> tasks = new ArrayDeque<>();

    private final List<Waiting> timers = new ArrayList<>();

    private long now = 1_000_000;

    @Override
    public synchronized void execute(Runnable task)
    {
        tasks.add(task);
    }

    @Override
    public synchronized long now()
    {
        return now;
    }

    @Override
    public synchronized Timer schedule(Runnable task, long delayMillis)
    {
        Waiting waiting = new Waiting(now + delayMillis, task);
        timers.add(waiting);
        return () -> remove(waiting);
    }

    private synchronized void remove(Waiting waiting)
    {
        timers.remove(waiting);
    }

    /** Runs all tasks, and the timers that are due now, until nothing is left. */
    public void run()
    {
        advance(0);
    }

    /** Moves the clock, running every timer at its time. A running task may call it too: then others overtake it. */
    public void advance(long millis)
    {
        long end = now() + millis;
        runTasks();
        Waiting next = takeDue(end);
        while (next != null)
        {
            next.task().run();
            runTasks();
            next = takeDue(end);
        }
        synchronized (this)
        {
            now = Math.max(now, end);
        }
    }

    public synchronized int timers()
    {
        return timers.size();
    }

    private void runTasks()
    {
        Runnable task = poll();
        for (int count = 0; task != null; count++)
        {
            if (count > TOO_MANY)
            {
                throw new AssertionError("The tasks never end");
            }
            task.run();
            task = poll();
        }
    }

    private synchronized Runnable poll()
    {
        return tasks.poll();
    }

    private synchronized Waiting takeDue(long end)
    {
        Waiting next = timers.stream().filter(timer -> timer.due() <= end)
            .min(Comparator.comparingLong(Waiting::due)).orElse(null);
        if (next != null)
        {
            timers.remove(next);
            now = Math.max(now, next.due());
        }
        return next;
    }

    private record Waiting(long due, Runnable task)
    {
    }
}
