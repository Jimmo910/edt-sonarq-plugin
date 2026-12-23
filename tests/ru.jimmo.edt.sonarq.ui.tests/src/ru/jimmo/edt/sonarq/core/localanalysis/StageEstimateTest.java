/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** Tests for {@link StageEstimate}. */
public class StageEstimateTest
{
    private static final int TOTAL = 10_000;

    /** The analysed files, the elapsed and the remaining seconds. */
    private static final int[][] REAL_RUN = {
        { 3, 0, 5 }, { 15, 1, 145 }, { 16, 2, 271 }, { 25, 6, 518 }, { 42, 7, 357 }, { 69, 8, 245 },
        { 96, 9, 195 }, { 130, 10, 158 }, { 165, 11, 134 }, { 212, 12, 111 }, { 253, 13, 99 }, { 280, 14, 95 },
        { 297, 15, 95 }, { 324, 16, 91 }, { 382, 17, 80 }, { 433, 18, 72 }, { 476, 19, 68 }, { 511, 20, 65 },
        { 537, 21, 64 }, { 570, 22, 62 }, { 597, 23, 61 }, { 629, 24, 59 }, { 665, 25, 57 }, { 737, 26, 51 },
        { 778, 27, 48 }, { 818, 28, 46 }, { 855, 29, 45 }, { 896, 30, 43 }, { 928, 31, 41 }, { 968, 32, 40 },
        { 993, 33, 39 }, { 999, 34, 40 }, { 1040, 35, 38 }, { 1071, 36, 37 }, { 1115, 37, 35 }, { 1154, 38, 33 },
        { 1177, 39, 33 }, { 1230, 40, 31 }, { 1280, 41, 28 }, { 1318, 42, 27 }, { 1354, 43, 26 }, { 1398, 44, 24 },
        { 1462, 45, 22 }, { 1532, 46, 19 }, { 1586, 47, 17 }, { 1628, 48, 16 }, { 1697, 49, 14 }, { 1763, 50, 11 },
        { 1815, 51, 10 }, { 1889, 52, 8 }, { 1969, 53, 5 }, { 2073, 54, 2 }, { 2129, 55, 1 }, { 2168, 56, 0 },
        { 2179, 57, 0 }, { 2180, 107, 0 }, { 2184, 107, 0 }, { 2184, 107, 0 } };

    private static final int REAL_END = 107;

    private final StageEstimate estimate = new StageEstimate();

    private CheckStage next(int done, long elapsed, long remaining)
    {
        return estimate.next(new EngineProgress(done, TOTAL, elapsed, remaining));
    }

    private int minutes(long elapsed, long remaining)
    {
        CheckStage stage = next(1000, elapsed, remaining);
        assertEquals(CheckStage.Kind.ANALYZING, stage.kind());
        return stage.minutes();
    }

    /** Every update of a real run whose last four files took 50 seconds. */
    @Test
    public void aRealRunIsToldCalmlyAndNoTimeIsFarFromTheTruth()
    {
        List<CheckStage> told = new ArrayList<>();
        for (int[] step : REAL_RUN)
        {
            CheckStage stage = estimate.next(new EngineProgress(step[0], 2184, step[1], step[2]));
            if (stage.minutes() != CheckStage.UNKNOWN)
            {
                double truth = (REAL_END - step[1]) / 60.0;
                assertTrue(step[1] + " s: " + stage, truth <= 2 * stage.minutes() && stage.minutes() <= 2 * truth);
            }
            if (told.isEmpty() || !told.getLast().equals(stage))
            {
                told.add(stage);
            }
        }
        assertEquals(List.of(CheckStage.analyzing(CheckStage.UNKNOWN), CheckStage.analyzing(2),
            CheckStage.analyzing(1), CheckStage.LAST_FILES, CheckStage.LISTING), told);
    }

    @Test
    public void aContradictedTimeIsWithdrawnAtOnce()
    {
        assertEquals(1, minutes(100, 40));
        assertEquals("a longer estimate", 2, minutes(101, 99));
        assertEquals("no estimate any more", CheckStage.UNKNOWN, minutes(102, EngineProgress.UNKNOWN));
    }

    @Test
    public void theTimeIsRounded()
    {
        long[][] expected = { { 4, 1 }, { 60, 1 }, { 89, 1 }, { 90, 2 }, { 290, 5 }, { 629, 10 }, { 631, 10 },
            { 800, 15 }, { 3600, 60 }, { 3700, 60 }, { 3800, CheckStage.OVER_AN_HOUR }, { 90_000, 61 } };
        for (long[] pair : expected)
        {
            assertEquals(pair[0] + " seconds", pair[1], new StageEstimate()
                .next(new EngineProgress(1000, TOTAL, 100, pair[0])).minutes());
        }
    }

    @Test
    public void theTimeDoesNotJump()
    {
        assertEquals(5, minutes(100, 300));
        assertEquals("too early for a change", 5, minutes(105, 230));
        assertEquals("a little more is not told", 5, minutes(110, 380));
        assertEquals(4, minutes(111, 230));
        assertEquals("nor back at the border", 4, minutes(130, 275));
        assertEquals("much more is told at once", 8, minutes(131, 480));
    }

    @Test
    public void theTimeIsNotToldTooEarly()
    {
        assertEquals(CheckStage.UNKNOWN, minutes(14, 300));
        assertEquals(CheckStage.UNKNOWN, next(199, 60, 3000).minutes());
        assertEquals(50, next(200, 61, 3000).minutes());
    }

    @Test
    public void anUnknownTimeIsNotTold()
    {
        assertEquals(CheckStage.UNKNOWN, minutes(EngineProgress.UNKNOWN, EngineProgress.UNKNOWN));
        assertEquals(CheckStage.LAST_FILES, next(9900, EngineProgress.UNKNOWN, EngineProgress.UNKNOWN));
    }

    @Test
    public void theLastFilesStayTheLastOnes()
    {
        assertEquals(CheckStage.LAST_FILES, next(9500, 100, 3));
        assertEquals("a slow file makes the average longer", CheckStage.LAST_FILES, next(9510, 200, 10));
        assertEquals(CheckStage.LISTING, next(TOTAL, 201, 0));
    }
}
