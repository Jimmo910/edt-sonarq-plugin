/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

/**
 * Makes a calm statement of the numbers of the engine. Its estimate jumps at the beginning and says zero while the last
 * files, often large ones, are still analysed. One instance follows one analysis.
 */
public final class StageEstimate
{
    /** The estimate means nothing before that many seconds. */
    private static final int WARM_UP = 15;

    /** The estimate means nothing before that share of the files, in per cent. */
    private static final int FIRST_SHARE = 2;

    /** From that share on, in per cent, the remaining files decide about the time and not the average. */
    private static final int LAST_SHARE = 99;

    /** With that many seconds left by the average the rest depends on single files. */
    private static final int LAST_SECONDS = 3;

    /** A shown time stays at least that many seconds. */
    private static final int HOLD = 10;

    private int shown = CheckStage.UNKNOWN;

    /** When the shown time was chosen, in seconds of the analysis. */
    private long shownAt;

    private boolean lastFiles;

    /**
     * @param progress the newest numbers of the engine, not {@code null}
     * @return what to say about them, never {@code null}
     */
    public CheckStage next(EngineProgress progress)
    {
        if (progress.done() >= progress.total())
        {
            return CheckStage.LISTING;
        }
        boolean meaningful = progress.elapsed() >= WARM_UP && progress.remaining() >= 0
            && progress.done() * 100L >= progress.total() * (long)FIRST_SHARE;
        lastFiles |= progress.done() * 100L >= progress.total() * (long)LAST_SHARE
            || meaningful && progress.remaining() <= LAST_SECONDS;
        if (lastFiles)
        {
            return CheckStage.LAST_FILES;
        }
        if (meaningful)
        {
            follow(progress);
        }
        else
        {
            shown = CheckStage.UNKNOWN;
        }
        return CheckStage.analyzing(shown);
    }

    /** The time goes down step by step and up only when it is clearly longer. */
    private void follow(EngineProgress progress)
    {
        int minutes = rounded(progress.remaining());
        boolean less = minutes < shown && progress.elapsed() - shownAt >= HOLD;
        boolean more = minutes > shown && progress.remaining() > shown * 75L + 20;
        if (shown == CheckStage.UNKNOWN || less || more)
        {
            shown = minutes;
            shownAt = progress.elapsed();
        }
    }

    /**
     * Up to ten minutes exact to the minute, then to five minutes. Never less than a minute: single files decide about
     * the end.
     */
    private static int rounded(long seconds)
    {
        long minutes = Math.max(1, Math.round(seconds / 60.0));
        long steps = minutes <= 10 ? minutes : Math.round(seconds / 300.0) * 5;
        return steps > 60 ? CheckStage.OVER_AN_HOUR : (int)steps;
    }
}
