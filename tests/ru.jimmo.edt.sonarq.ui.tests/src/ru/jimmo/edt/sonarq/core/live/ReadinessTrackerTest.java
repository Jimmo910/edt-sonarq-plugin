/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import static org.junit.Assert.assertEquals;

import java.time.Duration;

import org.junit.Test;

/** Tests {@link ReadinessTracker} with an artificial clock. */
public class ReadinessTrackerTest
{
    private final ReadinessTracker tracker = new ReadinessTracker(Duration.ofNanos(10), Duration.ofNanos(100), 0L);

    @Test
    public void silenceWithoutProgressIsReadiness()
    {
        assertEquals(100L, tracker.remainingNanos(0L));
        tracker.activity(50L);
        assertEquals(1L, tracker.remainingNanos(149L));
        assertEquals(0L, tracker.remainingNanos(150L));
    }

    @Test
    public void indicatorWithoutStepsDoesNotShortenTheWait()
    {
        tracker.progress("a", "begin", 1L);
        assertEquals(ReadinessTracker.UNKNOWN, tracker.remainingNanos(1000L));
        tracker.progress("a", "end", 1000L);
        assertEquals(100L, tracker.remainingNanos(1000L));
    }

    @Test
    public void indicatorWithStepsEndsTheWait()
    {
        tracker.progress("a", "begin", 1L);
        tracker.progress("b", "begin", 2L);
        tracker.progress("b", "report", 3L);
        tracker.progress("b", "end", 4L);
        assertEquals("another indicator is running", ReadinessTracker.UNKNOWN, tracker.remainingNanos(500L));
        tracker.progress("a", "end", 500L);
        assertEquals(10L, tracker.remainingNanos(500L));
        assertEquals(0L, tracker.remainingNanos(510L));
    }
}
