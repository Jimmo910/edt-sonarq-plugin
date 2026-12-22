/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.util.Arrays;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.model.TextRange;

/**
 * Turns lines and columns into the character offsets of one text, as markers and annotations need them.
 *
 * <p>The text is the one of the editor's document: without a byte order mark, with its real line delimiters.
 * A tab counts as one character, like in SonarQube's ranges.
 */
public final class TextOffsets
{
    private final String text;

    /** The offset of the first character of every line. */
    private final int[] starts;

    /** The offset after the last character of every line, its delimiter excluded. */
    private final int[] ends;

    private TextOffsets(String text, int[] starts, int[] ends)
    {
        this.text = text;
        this.starts = starts;
        this.ends = ends;
    }

    /**
     * @param text the text, not {@code null}
     * @return its offsets, never {@code null}
     */
    public static TextOffsets of(String text)
    {
        int[] starts = new int[64];
        int[] ends = new int[64];
        int lines = 0;
        int position = 0;
        while (position < text.length())
        {
            char character = text.charAt(position);
            if (character != '\n' && character != '\r')
            {
                position++;
                continue;
            }
            ends[lines] = position;
            boolean pair = character == '\r' && position + 1 < text.length() && text.charAt(position + 1) == '\n';
            position += pair ? 2 : 1;
            lines++;
            if (lines == starts.length)
            {
                starts = Arrays.copyOf(starts, lines * 2);
                ends = Arrays.copyOf(ends, lines * 2);
            }
            starts[lines] = position;
        }
        ends[lines] = text.length();
        return new TextOffsets(text, Arrays.copyOf(starts, lines + 1), Arrays.copyOf(ends, lines + 1));
    }

    /**
     * @return the number of lines, at least 1
     */
    public int lines()
    {
        return starts.length;
    }

    /**
     * @param line the 1-based line, which must exist
     * @return the offset of its first character
     */
    public int startOf(int line)
    {
        return starts[line - 1];
    }

    /**
     * @param line the 1-based line, which must exist
     * @return the line without its delimiter, never {@code null}
     */
    public String line(int line)
    {
        return text.substring(starts[line - 1], ends[line - 1]);
    }

    /**
     * Finds the text to underline for an issue.
     *
     * @param line the 1-based line of the issue
     * @param range the exact range, or {@code null} when it is not known. It is used only when it starts at
     *     {@code line} and inside that line; an end beyond the text is cut
     * @return the exact range, else the line without its indentation and trailing blanks (empty for a blank line);
     *     nothing when the text has no such line
     */
    public Optional<CharRange> locate(int line, TextRange range)
    {
        if (line < 1 || line > lines())
        {
            return Optional.empty();
        }
        CharRange exact = range != null && range.startLine() == line ? exact(range) : null;
        return Optional.of(exact != null ? exact : content(line));
    }

    /**
     * @return the offsets of the range, or {@code null} when it does not fit this text
     */
    private CharRange exact(TextRange range)
    {
        int start = starts[range.startLine() - 1] + range.startColumn();
        if (range.startColumn() < 0 || start >= ends[range.startLine() - 1])
        {
            return null;
        }
        int endLine = Math.min(range.endLine(), lines());
        if (endLine < range.startLine())
        {
            return null;
        }
        int end = endLine < range.endLine() ? ends[endLine - 1]
            : Math.min(starts[endLine - 1] + range.endColumn(), ends[endLine - 1]);
        return end > start ? new CharRange(start, end) : null;
    }

    private CharRange content(int line)
    {
        int start = starts[line - 1];
        int end = ends[line - 1];
        while (start < end && Character.isWhitespace(text.charAt(start)))
        {
            start++;
        }
        while (end > start && Character.isWhitespace(text.charAt(end - 1)))
        {
            end--;
        }
        return new CharRange(start, end);
    }

    /**
     * A piece of a text.
     *
     * @param start the offset of the first character
     * @param end the offset after the last character
     */
    public record CharRange(int start, int end)
    {
        /**
         * @return the number of characters
         */
        public int length()
        {
            return end - start;
        }
    }
}
