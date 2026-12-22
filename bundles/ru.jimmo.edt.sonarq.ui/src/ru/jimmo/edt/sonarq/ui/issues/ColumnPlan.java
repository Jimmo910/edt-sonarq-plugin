/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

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
}
