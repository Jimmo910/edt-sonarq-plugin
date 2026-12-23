/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How far the engine says it is.
 *
 * @param done the number of analysed files, at most {@code total}
 * @param total the number of files, positive
 * @param elapsed the seconds since the first file was begun, {@link #UNKNOWN} when they are not told
 * @param remaining the seconds the engine expects to need for the other files, {@link #UNKNOWN} when they are not
 *     told. It takes them all for equal, so it says zero while the last ones may still take a minute
 */
public record EngineProgress(int done, int total, long elapsed, long remaining)
{
    /** Instead of a time that is not told. */
    public static final long UNKNOWN = -1;

    /** For example {@code Analyzing files...  30% [======      ]  665/2184 (0:00:25 / 0:00:57)}. */
    private static final Pattern LINE = Pattern.compile("\\s*Analyzing files\\.*\\s+\\d{1,3}% \\D{0,400}" //$NON-NLS-1$
        + "(\\d{1,9})/(\\d{1,9})" //$NON-NLS-1$
        + "(?:\\s+\\((\\d{1,6}):(\\d\\d):(\\d\\d) / (?:(\\d{1,6}):(\\d\\d):(\\d\\d)|\\?)\\))?\\s*"); //$NON-NLS-1$

    /**
     * @param line a line of the output, not {@code null}
     * @return the progress it tells, or {@code null} when it is another line
     */
    static EngineProgress parse(String line)
    {
        Matcher matcher = LINE.matcher(line);
        if (!matcher.matches())
        {
            return null;
        }
        int total = Integer.parseInt(matcher.group(2));
        return total == 0 ? null : new EngineProgress(Math.min(total, Integer.parseInt(matcher.group(1))), total,
            seconds(matcher, 3), seconds(matcher, 6));
    }

    private static long seconds(Matcher matcher, int group)
    {
        return matcher.group(group) == null ? UNKNOWN : Long.parseLong(matcher.group(group)) * 3600
            + Long.parseLong(matcher.group(group + 1)) * 60 + Long.parseLong(matcher.group(group + 2));
    }
}
