/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.suppress;

/**
 * Finds the comments of a BSL module, so that a string with two slashes is not taken for one.
 *
 * <p>Knows string literals with doubled quotes, literals continued by lines that begin with {@code |}, among which
 * there may be lines with comments, and date literals. Has to be given all lines of a module in order.
 */
public final class BslCommentScanner
{
    /** What {@link #next} returns for a line without a comment. */
    public static final int NONE = -1;

    private static final char QUOTE = '"';

    /** Whether the last line ended inside a string literal. */
    private boolean inString;

    /**
     * Reads the next line.
     *
     * @param line the line without its delimiter, not {@code null}
     * @return the offset of the two slashes that begin the comment, or {@link #NONE}
     */
    public int next(String line)
    {
        int start = 0;
        while (start < line.length() && Character.isWhitespace(line.charAt(start)))
        {
            start++;
        }
        if (start == line.length())
        {
            return NONE;
        }
        if (isComment(line, start))
        {
            // Also between the lines of a string literal.
            return start;
        }
        if (inString)
        {
            // Without the bar the literal was never closed, and this is code again.
            inString = line.charAt(start) == '|';
        }
        return inString ? afterString(line, start + 1) : inCode(line, start);
    }

    private int inCode(String line, int from)
    {
        int position = from;
        while (position < line.length())
        {
            char character = line.charAt(position);
            if (character == QUOTE)
            {
                return afterString(line, position + 1);
            }
            if (isComment(line, position))
            {
                return position;
            }
            int end = character == '\'' ? line.indexOf('\'', position + 1) : NONE;
            position = Math.max(position, end) + 1;
        }
        return NONE;
    }

    /** Goes on inside a string literal. */
    private int afterString(String line, int from)
    {
        int end = line.indexOf(QUOTE, from);
        while (end >= 0 && end + 1 < line.length() && line.charAt(end + 1) == QUOTE)
        {
            end = line.indexOf(QUOTE, end + 2);
        }
        inString = end < 0;
        return inString ? NONE : inCode(line, end + 1);
    }

    private static boolean isComment(String line, int position)
    {
        return line.startsWith("//", position); //$NON-NLS-1$
    }
}
