/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * The texts of the row of a group: the title, a detail and the number of issues, one after another over the whole width
 * of the list. The row consists of several cells, and a cell can draw only inside itself. So all cells use the same
 * positions, and each of them draws the parts it touches.
 *
 * @param parts the texts from left to right, not {@code null}
 */
public record GroupLine(List<Part> parts)
{
    private static final int GAP = 8;

    /** What a text is. */
    public enum Role
    {
        /** The name of the group, in bold. */
        TITLE,
        /** Secondary text. */
        NOTE
    }

    /**
     * A text at its place.
     *
     * @param role what it is, not {@code null}
     * @param text the text, cut to its room, not {@code null}
     * @param x the left edge
     * @param width the width
     */
    public record Part(Role role, String text, int x, int width)
    {
    }

    /** Copies the list. */
    public GroupLine
    {
        parts = List.copyOf(parts);
    }

    /**
     * Places the texts. The number always stays; the title is cut before it, the detail gets what is left.
     *
     * @param group the group, not {@code null}
     * @param left the left edge of the title
     * @param right the right edge of the list
     * @param bold gives the width of a text of the title, not {@code null}
     * @param plain gives the width of the other texts, not {@code null}
     * @return the places, never {@code null}
     */
    public static GroupLine compute(IssueGroup group, int left, int right, ToIntFunction<String> bold,
        ToIntFunction<String> plain)
    {
        String count = String.valueOf(group.issues().size());
        int room = right - GAP - left - GAP - plain.applyAsInt(count);
        List<Part> parts = new ArrayList<>();
        int x = add(parts, Role.TITLE, TextCut.cut(group.title(), room, bold), left, bold);
        x = add(parts, Role.NOTE, TextCut.cut(group.detail(), room - (x - left), plain), x, plain);
        add(parts, Role.NOTE, count, x, plain);
        return new GroupLine(parts);
    }

    private static int add(List<Part> parts, Role role, String text, int x, ToIntFunction<String> measure)
    {
        if (text.isEmpty())
        {
            return x;
        }
        int width = measure.applyAsInt(text);
        parts.add(new Part(role, text, x, width));
        return x + width + GAP;
    }

    /**
     * @param left the left edge of a cell
     * @param right its right edge
     * @return the texts that are at least partly inside the cell, never {@code null}
     */
    public List<Part> touching(int left, int right)
    {
        return parts.stream().filter(part -> part.x() < right && part.x() + part.width() > left).toList();
    }
}
