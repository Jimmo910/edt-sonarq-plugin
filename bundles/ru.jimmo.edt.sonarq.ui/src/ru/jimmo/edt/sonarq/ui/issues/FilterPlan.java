/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * The layout of the tabs, the search and the severity switches: one line when everything fits, otherwise the tabs
 * get a line of their own, and in a very narrow panel the search does too. The switches lose their names before the
 * search gets too short, the tabs are shortened last.
 *
 * @param lines the number of lines, from one to three
 * @param shortTabs whether the tabs have short names
 * @param shortChips whether the severity switches and the grouping have no names
 * @param search the width of the search field
 */
public record FilterPlan(int lines, boolean shortTabs, boolean shortChips, int search)
{
    private static final int MIN_SEARCH = 160;

    /** A shorter field gets a line of its own. */
    private static final int TINY_SEARCH = 90;

    private static final int MAX_SEARCH = 250;

    /**
     * The widths the parts need, with the gaps after them.
     *
     * @param tabs the tabs
     * @param chips the severity switches, the grouping and the button of the details
     * @param shortChips the same without names
     */
    public record Needs(int tabs, int chips, int shortChips)
    {
    }

    /**
     * @param width the width without the margins
     * @param needs the widths the parts need, not {@code null}
     * @return the layout, never {@code null}
     */
    public static FilterPlan compute(int width, Needs needs)
    {
        if (needs.tabs() + needs.chips() + MIN_SEARCH <= width)
        {
            return new FilterPlan(1, false, false,
                Math.min(MAX_SEARCH, width - needs.tabs() - needs.chips()));
        }
        if (needs.tabs() + needs.shortChips() + MIN_SEARCH <= width)
        {
            return new FilterPlan(1, false, true,
                Math.min(MAX_SEARCH, width - needs.tabs() - needs.shortChips()));
        }
        boolean shortChips = needs.chips() + MIN_SEARCH > width;
        int search = width - (shortChips ? needs.shortChips() : needs.chips());
        boolean ownLine = search < TINY_SEARCH;
        return new FilterPlan(ownLine ? 3 : 2, needs.tabs() > width, shortChips, ownLine ? width : search);
    }
}
