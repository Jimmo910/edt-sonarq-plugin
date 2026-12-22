/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.suppress;

/**
 * How line numbers move when a line is wrapped in the pair of suppression comments {@link BslSuppression#insert}
 * writes. Until the markers of the file are written anew, another suppression would otherwise wrap a wrong line.
 */
public final class SuppressionLineShift
{
    private SuppressionLineShift()
    {
    }

    /**
     * Moves one line number.
     *
     * @param line the 1-based line number recorded before the edit
     * @param codeLine the 1-based line the {@code -off}/{@code -on} comments were wrapped around
     * @return {@code line + 1} for the wrapped line itself (pushed down by the {@code -off} comment),
     *     {@code line + 2} for anything below it (pushed down by both comments), {@code line} unchanged for
     *     anything above it
     */
    public static int shiftedLine(int line, int codeLine)
    {
        if (line == codeLine)
        {
            return line + 1;
        }
        if (line > codeLine)
        {
            return line + 2;
        }
        return line;
    }
}
