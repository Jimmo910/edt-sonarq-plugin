/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.concurrent.Executor;

/**
 * Runs the background work of the sessions and tells the time, so that tests can do both by hand. Tasks may run in
 * parallel. A closed scheduler drops everything it is given.
 */
public interface SessionScheduler extends Executor
{
    /**
     * @return the time in milliseconds from an arbitrary point; never goes back
     */
    long now();

    /**
     * Runs a task later.
     *
     * @param task the task, not {@code null}
     * @param delayMillis the delay in milliseconds, not negative
     * @return cancels the task as long as it has not started, never {@code null}
     */
    Timer schedule(Runnable task, long delayMillis);

    /** A task that waits for its time. */
    @FunctionalInterface
    interface Timer
    {
        /** Drops the task, unless it has started. */
        void cancel();
    }
}
