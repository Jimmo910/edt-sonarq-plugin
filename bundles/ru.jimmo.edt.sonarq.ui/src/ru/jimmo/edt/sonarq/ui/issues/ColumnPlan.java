/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.Arrays;
import java.util.List;

/**
 * The widths of the columns of the list. The message always gets the most space; in a narrow list the rule goes
 * first, then the origin becomes an icon, then the module goes.
 *
 * @param message the width of the message
 * @param module the width of the module, {@code 0} when it is hidden
 * @param origin the width of the origin
 * @param originAsIcon whether the origin is shown without its text
 * @param line the width of the line number
 * @param rule the width of the rule, {@code 0} when it is hidden
 */
public record ColumnPlan(int message, int module, int origin, boolean originAsIcon, int line, int rule)
{
    /** The message does not get narrower than this while another column can give way. */
    private static final int MIN_MESSAGE = 260;

    /** The part of the list the message takes at least, in percent. */
    private static final int MESSAGE_SHARE = 40;

    /** The columns in their order. */
    public enum Column
    {
        /** The severity as an icon and the message. */
        MESSAGE,
        /** The module. */
        MODULE,
        /** Who found the issue. */
        ORIGIN,
        /** The line number. */
        LINE,
        /** The key of the rule. */
        RULE
    }

    /**
     * The widths the texts of the columns need.
     *
     * @param module the module
     * @param originText the origin with its text
     * @param originIcon the origin as an icon
     * @param line the line number
     * @param rule the rule
     */
    public record Needs(int module, int originText, int originIcon, int line, int rule)
    {
    }

    /**
     * @param width the width of the list
     * @param grouping the grouping: a column that would repeat the title of the group is not shown, not
     *     {@code null}
     * @param needs the widths the columns need, not {@code null}
     * @return the widths, never {@code null}; their sum is {@code width}
     */
    public static ColumnPlan compute(int width, Grouping grouping, Needs needs)
    {
        int message = Math.max(MIN_MESSAGE, width * MESSAGE_SHARE / 100);
        int module = grouping == Grouping.MODULE ? 0 : needs.module();
        int rule = grouping == Grouping.RULE ? 0 : needs.rule();
        int origin = needs.originText();
        if (width - module - origin - needs.line() - rule < message)
        {
            rule = 0;
        }
        if (width - module - origin - needs.line() < message)
        {
            origin = needs.originIcon();
        }
        if (width - module - origin - needs.line() < message)
        {
            int left = width - origin - needs.line() - message;
            module = left >= needs.module() / 2 && module > 0 ? left : 0;
        }
        return new ColumnPlan(Math.max(0, width - module - origin - needs.line() - rule), module, origin,
            origin != needs.originText(), needs.line(), rule);
    }

    /**
     * Fits the same columns into another width while the user is still changing it. The message takes the difference;
     * when it gets too narrow, the module and the rule give way, but no column disappears.
     *
     * @param width the new width of the list
     * @return the widths, never {@code null}; their sum is {@code width} unless it is tiny
     */
    public ColumnPlan resized(int width)
    {
        int room = Math.max(0, width - origin - line);
        int secondary = module + rule;
        int left = Math.min(secondary, Math.max(0, room - Math.min(MIN_MESSAGE, room / 2)));
        int newModule = module == 0 ? 0 : Math.max(1, left * module / secondary);
        int newRule = rule == 0 ? 0 : Math.max(1, left * rule / secondary);
        return new ColumnPlan(Math.max(1, room - newModule - newRule), newModule, origin, originAsIcon, line, newRule);
    }

    /**
     * Gives the columns to create. A hidden one must not exist: on macOS a column without a width still takes the gap
     * between two cells, where nothing is painted, and makes the list wider than its window.
     *
     * @return the columns that are shown, in their order, never {@code null}
     */
    public List<Column> columns()
    {
        return Arrays.stream(Column.values()).filter(column -> column == Column.MESSAGE || width(column) > 0)
            .toList();
    }

    /**
     * @param column a column, not {@code null}
     * @return its width, {@code 0} when it is hidden
     */
    public int width(Column column)
    {
        return switch (column)
        {
            case MESSAGE -> message;
            case MODULE -> module;
            case ORIGIN -> origin;
            case LINE -> line;
            case RULE -> rule;
        };
    }
}
