/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

/** Growing pauses between attempts that keep failing. */
final class Backoff
{
    private final long first;

    private final long longest;

    private long next;

    /**
     * @param firstMillis the first pause in milliseconds
     * @param longestMillis the longest one
     */
    Backoff(long firstMillis, long longestMillis)
    {
        this.first = firstMillis;
        this.longest = longestMillis;
        this.next = firstMillis;
    }

    /**
     * @return the pause after another failure, twice as long as the one before
     */
    long failed()
    {
        long pause = next;
        next = Math.min(longest, next * 2);
        return pause;
    }

    /** Starts from the first pause again. */
    void succeeded()
    {
        next = first;
    }
}
