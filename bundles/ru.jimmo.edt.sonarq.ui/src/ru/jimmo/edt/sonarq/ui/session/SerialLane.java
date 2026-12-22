/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Runs tasks one after another, in order, on the threads of another executor. A failed task does not stop the rest. */
final class SerialLane implements Executor
{
    private final Executor pool;

    private final Consumer<Throwable> failures;

    /** Guarded by {@code this}, as the flags. */
    private final Deque<Runnable> tasks = new ArrayDeque<>();

    private boolean running;

    private boolean closed;

    /**
     * @param pool runs the tasks, not {@code null}
     * @param failures gets what a task throws, not {@code null}
     */
    SerialLane(Executor pool, Consumer<Throwable> failures)
    {
        this.pool = pool;
        this.failures = failures;
    }

    @Override
    public void execute(Runnable task)
    {
        synchronized (this)
        {
            if (closed)
            {
                return;
            }
            tasks.add(task);
            if (running)
            {
                return;
            }
            running = true;
        }
        pool.execute(this::runAll);
    }

    /** Drops the waiting tasks and all later ones. The running one is not stopped. */
    synchronized void close()
    {
        closed = true;
        tasks.clear();
    }

    private void runAll()
    {
        Runnable task = next();
        while (task != null)
        {
            try
            {
                task.run();
            }
            catch (RuntimeException | LinkageError | StackOverflowError e)
            {
                failures.accept(e);
            }
            task = next();
        }
    }

    private synchronized Runnable next()
    {
        Runnable task = tasks.poll();
        running = task != null;
        return task;
    }
}
