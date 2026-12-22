/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.HistogramDiff;
import org.eclipse.jgit.diff.Sequence;
import org.eclipse.jgit.diff.SequenceComparator;

/**
 * Which line of one text became which line of another one, found by a line diff.
 *
 * <p>Indentation and trailing whitespace are ignored. Lines of a replaced hunk that differ only in inner spaces
 * are mapped too when they are unique in the hunk. Lines are 1-based; {@code 0} stands for "no line".
 */
final class LineMap
{
    private static final int NO_HUNK = -1;

    private final List<Edit> hunks;

    private final int[] newLineOf;

    private final int[] hunkOfOld;

    private final int[] hunkOfNew;

    /** Whether a new line has an old counterpart. */
    private final boolean[] mappedNew;

    /**
     * @param from the old text, not {@code null}
     * @param to the new text, not {@code null}
     */
    LineMap(SourceText from, SourceText to)
    {
        newLineOf = new int[from.size() + 1];
        hunkOfOld = new int[from.size() + 1];
        hunkOfNew = new int[to.size() + 1];
        mappedNew = new boolean[to.size() + 1];
        Arrays.fill(hunkOfOld, NO_HUNK);
        Arrays.fill(hunkOfNew, NO_HUNK);
        hunks = from.sameLines(to) ? List.of()
            : new HistogramDiff().diff(new LineComparator(), new Lines(from), new Lines(to));
        int oldIndex = 0;
        int newIndex = 0;
        for (int hunk = 0; hunk < hunks.size(); hunk++)
        {
            Edit edit = hunks.get(hunk);
            mapEqual(oldIndex, newIndex, edit.getBeginA() - oldIndex);
            Arrays.fill(hunkOfOld, edit.getBeginA() + 1, edit.getEndA() + 1, hunk);
            Arrays.fill(hunkOfNew, edit.getBeginB() + 1, edit.getEndB() + 1, hunk);
            mapRespaced(from, to, edit);
            oldIndex = edit.getEndA();
            newIndex = edit.getEndB();
        }
        mapEqual(oldIndex, newIndex, from.size() - oldIndex);
    }

    /**
     * @param oldLine a line of the old text
     * @return the same line in the new text, or {@code 0}
     */
    int newLineOf(int oldLine)
    {
        return newLineOf[oldLine];
    }

    /**
     * @param newLine a line of the new text
     * @return whether the line has no counterpart in the old text
     */
    boolean isChanged(int newLine)
    {
        return !mappedNew[newLine];
    }

    /**
     * @return whether the texts differ in anything but whitespace at the edges of lines
     */
    boolean hasChanges()
    {
        return !hunks.isEmpty();
    }

    /**
     * @param oldLine a line of the old text without a counterpart
     * @return whether its whole hunk was deleted and nothing was put in its place
     */
    boolean isDeleted(int oldLine)
    {
        int hunk = hunkOfOld[oldLine];
        return hunk != NO_HUNK && hunks.get(hunk).getLengthB() == 0;
    }

    /**
     * @param oldLine a line of the old text
     * @param newLine a line of the new text
     * @return whether both lines are in the same changed hunk and neither has a counterpart
     */
    boolean mayBeRewritten(int oldLine, int newLine)
    {
        return newLineOf[oldLine] == 0 && isChanged(newLine) && hunkOfOld[oldLine] == hunkOfNew[newLine];
    }

    private void mapEqual(int oldIndex, int newIndex, int count)
    {
        for (int offset = 1; offset <= count; offset++)
        {
            map(oldIndex + offset, newIndex + offset);
        }
    }

    private void map(int oldLine, int newLine)
    {
        newLineOf[oldLine] = newLine;
        mappedNew[newLine] = true;
    }

    private void mapRespaced(SourceText from, SourceText to, Edit edit)
    {
        if (edit.getLengthA() == 0 || edit.getLengthB() == 0)
        {
            return;
        }
        Map<String, Integer> oldLines = uniqueLines(from, edit.getBeginA() + 1, edit.getEndA());
        Map<String, Integer> newLines = uniqueLines(to, edit.getBeginB() + 1, edit.getEndB());
        for (Map.Entry<String, Integer> entry : oldLines.entrySet())
        {
            int newLine = newLines.getOrDefault(entry.getKey(), 0);
            if (entry.getValue() > 0 && newLine > 0)
            {
                map(entry.getValue(), newLine);
            }
        }
    }

    /**
     * Indexes lines by their text without spaces.
     *
     * @param text the text, not {@code null}
     * @param first the first line
     * @param last the last line, inclusive
     * @return line text to line number, {@code 0} for a text that occurs more than once, never {@code null}
     */
    private static Map<String, Integer> uniqueLines(SourceText text, int first, int last)
    {
        Map<String, Integer> unique = new HashMap<>();
        for (int line = first; line <= last; line++)
        {
            String compact = text.compact(line);
            if (!compact.isEmpty())
            {
                unique.merge(compact, line, (one, other) -> 0);
            }
        }
        return unique;
    }

    /** The lines of a text as JGit's diff reads them. */
    private static final class Lines extends Sequence
    {
        private final String[] stripped;

        Lines(SourceText text)
        {
            stripped = new String[text.size()];
            for (int index = 0; index < stripped.length; index++)
            {
                stripped[index] = text.line(index + 1).strip();
            }
        }

        @Override
        public int size()
        {
            return stripped.length;
        }
    }

    /** Compares stripped lines. */
    private static final class LineComparator extends SequenceComparator<Lines>
    {
        @Override
        public boolean equals(Lines a, int ai, Lines b, int bi)
        {
            return a.stripped[ai].equals(b.stripped[bi]);
        }

        @Override
        public int hash(Lines lines, int index)
        {
            return lines.stripped[index].hashCode();
        }
    }
}
