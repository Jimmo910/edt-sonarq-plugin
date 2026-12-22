/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/**
 * Decides when the server has read the whole workspace.
 *
 * <p>The server answers {@code initialize} at once and fills its context afterwards; an analysis made earlier
 * misses cross-module facts. The protocol has no signal for the end of that work, and the texts of the progress
 * messages depend on the language and the version. What is used instead is the shape of the progress: the
 * indicator of the context reports a step for every file, the others only begin and end. So the server is ready
 * soon after an indicator with steps has ended and no other is running. If no such indicator comes (an empty
 * configuration, a server without progress), it is ready after a longer silence without running indicators. That
 * is only a guess, which an indicator started later refutes, see {@link #refuted()}.
 *
 * <p>Not thread-safe; the owner guards it.
 */
final class ReadinessTracker
{
    /** The answer of {@link #remainingNanos(long)} while an indicator is announced or running. */
    static final long UNKNOWN = Long.MAX_VALUE;

    private final long settleNanos;
    private final long silenceNanos;
    private final Set<String> running = new HashSet<>();
    private final Set<String> stepped = new HashSet<>();
    private boolean steppedEnded;
    private long lastActivity;

    /**
     * Creates a tracker.
     *
     * @param settle the pause after an indicator with steps has ended, not {@code null}
     * @param silence the pause when there was no such indicator, not {@code null}
     * @param now the current {@link System#nanoTime()}
     */
    ReadinessTracker(Duration settle, Duration silence, long now)
    {
        this.settleNanos = settle.toNanos();
        this.silenceNanos = silence.toNanos();
        this.lastActivity = now;
    }

    /**
     * Counts the silence from now on.
     *
     * @param now the current {@link System#nanoTime()}
     */
    void activity(long now)
    {
        lastActivity = now;
    }

    /**
     * Records that the server has announced an indicator, which counts as running from now on.
     *
     * @param token the indicator, not {@code null}
     * @param now the current {@link System#nanoTime()}
     */
    void created(String token, long now)
    {
        activity(now);
        running.add(token);
    }

    /**
     * Tells whether readiness concluded from silence was premature.
     *
     * @return {@code true} if an indicator is running and none with steps has ended yet
     */
    boolean refuted()
    {
        return !steppedEnded && !running.isEmpty();
    }

    /**
     * Records a progress message.
     *
     * @param token the indicator it belongs to, not {@code null}
     * @param kind {@code begin}, {@code report} or {@code end}, not {@code null}
     * @param now the current {@link System#nanoTime()}
     */
    void progress(String token, String kind, long now)
    {
        activity(now);
        switch (kind)
        {
        case "begin": //$NON-NLS-1$
            running.add(token);
            break;
        case "report": //$NON-NLS-1$
            running.add(token);
            stepped.add(token);
            break;
        case "end": //$NON-NLS-1$
            running.remove(token);
            steppedEnded |= stepped.remove(token);
            break;
        default:
            break;
        }
    }

    /**
     * How long to wait for readiness if nothing else happens.
     *
     * @param now the current {@link System#nanoTime()}
     * @return {@code 0} when ready, {@link #UNKNOWN} while an indicator is announced or running
     */
    long remainingNanos(long now)
    {
        if (!running.isEmpty())
        {
            return UNKNOWN;
        }
        return Math.max(0L, (steppedEnded ? settleNanos : silenceNanos) - (now - lastActivity));
    }
}
