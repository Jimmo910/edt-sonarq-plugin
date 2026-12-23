/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * One tab.
 *
 * @param tab the tab, not {@code null}
 * @param title its name, not {@code null}
 * @param shortTitle its name for a very narrow panel, not {@code null}
 * @param count the number of issues, or {@code -1} when it is not known
 * @param partial whether there may be more issues than the list has
 * @param selected whether the tab is open
 */
public record TabModel(IssuesTab tab, String title, String shortTitle, int count, boolean partial, boolean selected)
{
    /** The {@link #count()} of a tab whose issues are not known. */
    public static final int UNKNOWN = -1;

    /**
     * @return the text of the tab, never {@code null}
     */
    public String label()
    {
        return withCount(title);
    }

    /**
     * @return the text of the tab for a very narrow panel, never {@code null}
     */
    public String shortLabel()
    {
        return withCount(shortTitle);
    }

    private String withCount(String name)
    {
        return count == UNKNOWN ? name : name + ' ' + count + (partial ? "+" : ""); //$NON-NLS-1$ //$NON-NLS-2$
    }
}
