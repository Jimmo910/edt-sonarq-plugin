/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;

/**
 * The rows of the list after filtering and grouping.
 *
 * @param grouping the grouping, which decides about the columns
 * @param flat whether there is only one group, and its title is not shown
 * @param groups the groups that have rows, not {@code null}
 * @param shown the number of all rows
 */
public record IssueList(Grouping grouping, boolean flat, List<IssueGroup> groups, int shown)
{
    /** A list without rows. */
    public static final IssueList EMPTY = new IssueList(Grouping.NONE, true, List.of(), 0);

    /**
     * The place of a row.
     *
     * @param group the index of the group
     * @param row the index in the group, negative for the group itself
     */
    public record Position(int group, int row)
    {
    }

    /**
     * @param key the key of an issue, may be {@code null}
     * @return its place, empty when the list does not contain it
     */
    public Optional<Position> find(IssueKey key)
    {
        for (int group = 0; key != null && group < groups.size(); group++)
        {
            List<MergedIssue> issues = groups.get(group).issues();
            for (int row = 0; row < issues.size(); row++)
            {
                if (key.matches(issues.get(row)))
                {
                    return Optional.of(new Position(group, row));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * @param group the index of a group
     * @param expanded whether its rows are visible
     * @return the changed copy, never {@code null}
     */
    public IssueList withExpansion(int group, boolean expanded)
    {
        List<IssueGroup> changed = new ArrayList<>(groups);
        changed.set(group, groups.get(group).withExpansion(expanded));
        return new IssueList(grouping, flat, changed, shown);
    }

    /**
     * @param position a place in this list, not {@code null}
     * @return the issue there, never {@code null}
     */
    public MergedIssue at(Position position)
    {
        return groups.get(position.group()).issues().get(position.row());
    }

    /**
     * Finds the row to select when the selected issue disappeared.
     *
     * @param old the place the issue had, not {@code null}
     * @return the row that took its place, or the last one before it; empty when the list is empty
     */
    public Optional<Position> nearest(Position old)
    {
        if (groups.isEmpty())
        {
            return Optional.empty();
        }
        int group = Math.min(old.group(), groups.size() - 1);
        int last = groups.get(group).issues().size() - 1;
        return Optional.of(new Position(group, group < old.group() ? last : Math.min(old.row(), last)));
    }
}
