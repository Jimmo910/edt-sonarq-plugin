/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.suppress;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Tests for {@link SuppressionLineShift}. */
public class SuppressionLineShiftTest
{
    @Test
    public void shiftedLineLeavesLinesAboveTheSuppressionAlone()
    {
        assertEquals(1, SuppressionLineShift.shiftedLine(1, 10));
        assertEquals(9, SuppressionLineShift.shiftedLine(9, 10));
    }

    /** The wrapped line itself only moves down by the {@code -off} comment above it. */
    @Test
    public void shiftedLinePushesTheSuppressedLineDownByOne()
    {
        assertEquals(11, SuppressionLineShift.shiftedLine(10, 10));
        assertEquals(2, SuppressionLineShift.shiftedLine(1, 1));
    }

    /** Everything below moves down by both comments. */
    @Test
    public void shiftedLinePushesLinesBelowTheSuppressionDownByTwo()
    {
        assertEquals(13, SuppressionLineShift.shiftedLine(11, 10));
        assertEquals(1002, SuppressionLineShift.shiftedLine(1000, 10));
    }
}
