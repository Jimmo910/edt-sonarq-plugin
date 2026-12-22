/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * What the user chose in the view.
 *
 * @param tab the open tab, not {@code null}
 * @param search the search text, not {@code null}
 * @param hidden the severities switched off, not {@code null}
 * @param grouping the grouping, not {@code null}
 * @param expansion the groups the user expanded ({@code true}) or collapsed ({@code false}) by
 *     {@link IssueGroup#key()}; the others follow the default, not {@code null}
 */
public record ViewChoices(IssuesTab tab, String search, Set<SeverityGroup> hidden, Grouping grouping,
    Map<String, Boolean> expansion)
{
    /** The choices of a newly opened view. */
    public static final ViewChoices DEFAULT =
        new ViewChoices(IssuesTab.MY_CHANGES, "", Set.of(), Grouping.MODULE, Map.of()); //$NON-NLS-1$

    /** Copies the collections. */
    public ViewChoices
    {
        hidden = Set.copyOf(hidden);
        expansion = Map.copyOf(expansion);
    }

    /**
     * @param newTab the tab to open, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewChoices withTab(IssuesTab newTab)
    {
        return new ViewChoices(newTab, search, hidden, grouping, expansion);
    }

    /**
     * @param text the search text, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewChoices withSearch(String text)
    {
        return new ViewChoices(tab, text, hidden, grouping, expansion);
    }

    /**
     * @param newGrouping the grouping, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewChoices withGrouping(Grouping newGrouping)
    {
        return new ViewChoices(tab, search, hidden, newGrouping, expansion);
    }

    /**
     * Switches a severity on or off.
     *
     * @param severity the severity, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewChoices toggled(SeverityGroup severity)
    {
        Set<SeverityGroup> changed = EnumSet.noneOf(SeverityGroup.class);
        changed.addAll(hidden);
        if (!changed.remove(severity))
        {
            changed.add(severity);
        }
        return new ViewChoices(tab, search, changed, grouping, expansion);
    }

    /**
     * Remembers that the user expanded or collapsed a group.
     *
     * @param group the key of the group, not {@code null}
     * @param expanded whether it is expanded
     * @return the changed copy, never {@code null}
     */
    public ViewChoices withExpansion(String group, boolean expanded)
    {
        Map<String, Boolean> changed = new HashMap<>(expansion);
        changed.put(group, Boolean.valueOf(expanded));
        return new ViewChoices(tab, search, hidden, grouping, changed);
    }

    /**
     * @return the copy that shows every issue of the tab, never {@code null}
     */
    public ViewChoices withoutFilter()
    {
        return new ViewChoices(tab, "", Set.of(), grouping, expansion); //$NON-NLS-1$
    }

    /**
     * @return whether some issues of the tab may be hidden
     */
    public boolean isFiltered()
    {
        return !search.isBlank() || !hidden.isEmpty();
    }
}
