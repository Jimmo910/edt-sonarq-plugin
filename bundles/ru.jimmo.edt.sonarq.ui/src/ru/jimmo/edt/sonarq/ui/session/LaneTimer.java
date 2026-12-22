/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.concurrent.Executor;

/** A restartable timer. All methods must be called on its lane, where the action runs too. */
final class LaneTimer
{
    private final SessionScheduler scheduler;

    private final Executor lane;

    private final Runnable action;

    private SessionScheduler.Timer timer;

    /** Tells a run that was cancelled when it was already on its way. */
    private long generation;

    /**
     * @param scheduler measures the time, not {@code null}
     * @param lane runs the action, not {@code null}
     * @param action the action, not {@code null}
     */
    LaneTimer(SessionScheduler scheduler, Executor lane, Runnable action)
    {
        this.scheduler = scheduler;
        this.lane = lane;
        this.action = action;
    }

    /**
     * Runs the action once after a delay; an earlier start is forgotten.
     *
     * @param delayMillis the delay in milliseconds; a negative one counts as zero
     */
    void restart(long delayMillis)
    {
        cancel();
        long started = generation;
        timer = scheduler.schedule(() -> lane.execute(() ->
        {
            if (generation == started && timer != null)
            {
                timer = null;
                action.run();
            }
        }), Math.max(0, delayMillis));
    }

    /**
     * Runs the action once after a delay, unless it is going to run already.
     *
     * @param delayMillis the delay in milliseconds
     */
    void startUnlessRunning(long delayMillis)
    {
        if (timer == null)
        {
            restart(delayMillis);
        }
    }

    /**
     * @return whether the action is not going to run
     */
    boolean isIdle()
    {
        return timer == null;
    }

    /** Forgets the start, if there was one. */
    void cancel()
    {
        generation++;
        if (timer != null)
        {
            timer.cancel();
            timer = null;
        }
    }
}
