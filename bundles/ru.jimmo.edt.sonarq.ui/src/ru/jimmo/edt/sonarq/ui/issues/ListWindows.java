/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.HashMap;
import java.util.Map;

import ru.jimmo.edt.sonarq.ui.issues.IssueList.Position;

/**
 * Decides which groups and issues of a list get rows. A native tree needs tens of seconds to create or to remove tens
 * of thousands of rows, even a virtual one on Windows. A short list gets all of its rows. In a long one the top level
 * and every expanded group have a {@link RowWindow}, and together they stay near {@link #ROWS}.
 */
public final class ListWindows
{
    /** The number of issues of a short list, and about the most rows of a long one. */
    static final int ROWS = 2000;

    /** The room of an expanded group when the others already took everything. */
    static final int LEAST = 100;

    private final IssueList list;

    private final boolean complete;

    private RowWindow root;

    /** The windows of the groups with rows by the index of the group, only for a long list. */
    private final Map<Integer, RowWindow> open = new HashMap<>();

    /**
     * The beginning of a list, all groups without rows.
     *
     * @param list the list, not {@code null}
     */
    public ListWindows(IssueList list)
    {
        this.list = list;
        complete = list.shown() <= ROWS;
        int count = list.flat() ? list.shown() : list.groups().size();
        root = complete ? RowWindow.whole(count) : RowWindow.first(count, rootRoom());
    }

    /**
     * Keeps the places after new data came.
     *
     * @param newList the new list, not {@code null}
     * @return its windows, never {@code null}
     */
    public ListWindows following(IssueList newList)
    {
        ListWindows next = new ListWindows(newList);
        if (complete || next.complete || newList.flat() != list.flat() || newList.grouping() != list.grouping())
        {
            return next;
        }
        next.root = root.resized(next.root.count(), next.rootRoom());
        Map<String, RowWindow> former = new HashMap<>();
        open.forEach((group, window) -> former.put(list.groups().get(group.intValue()).key(), window));
        for (int i = next.root.start(); !newList.flat() && i < next.root.end(); i++)
        {
            IssueGroup group = newList.groups().get(i);
            RowWindow window = former.get(group.key());
            if (window != null && group.expanded())
            {
                next.open.put(Integer.valueOf(i), window.resized(group.issues().size(), next.room(i)));
            }
        }
        return next;
    }

    /**
     * @return whether every group and every issue has its row
     */
    public boolean complete()
    {
        return complete;
    }

    /**
     * @return the window of the top level: of the issues of a flat list, else of the groups; never {@code null}
     */
    public RowWindow root()
    {
        return root;
    }

    /**
     * @param group the index of a group
     * @return the window of its issues, {@code null} when they have no rows
     */
    public RowWindow group(int group)
    {
        return complete ? RowWindow.whole(list.groups().get(group).issues().size())
            : open.get(Integer.valueOf(group));
    }

    /**
     * Gives rows to the issues of a group that is being expanded.
     *
     * @param group the index of the group
     */
    public void open(int group)
    {
        if (!complete && group(group) == null)
        {
            open.put(Integer.valueOf(group), RowWindow.first(list.groups().get(group).issues().size(), room(group)));
        }
    }

    /**
     * Takes the rows of the issues of a folded group away.
     *
     * @param group the index of the group
     */
    public void close(int group)
    {
        open.remove(Integer.valueOf(group));
    }

    /**
     * Gives a row to an issue, and to its group.
     *
     * @param position the place of the issue, or of a group when its row is negative, not {@code null}
     */
    public void reveal(Position position)
    {
        if (complete)
        {
            return;
        }
        if (list.flat())
        {
            root = root.including(position.row(), rootRoom());
            return;
        }
        root = root.including(position.group(), rootRoom());
        closeOutside();
        if (position.row() >= 0)
        {
            RowWindow window = group(position.group());
            int room = room(position.group());
            open.put(Integer.valueOf(position.group()), window != null ? window.including(position.row(), room)
                : RowWindow.around(position.row(), list.groups().get(position.group()).issues().size(), room));
        }
    }

    /**
     * @param position the place of an issue, or of a group when its row is negative, not {@code null}
     * @return whether it has a row
     */
    public boolean contains(Position position)
    {
        if (list.flat())
        {
            return root.contains(position.row());
        }
        RowWindow window = position.row() >= 0 ? group(position.group()) : null;
        return root.contains(position.group())
            && (position.row() < 0 || window != null && window.contains(position.row()));
    }

    /**
     * Shows more of a list that has a rest.
     *
     * @param group the index of a group with rows, negative for the top level
     * @param later whether to go on after the window, else before it
     * @return the index of the new element next to the old ones
     */
    public int page(int group, boolean later)
    {
        RowWindow window = group < 0 ? root : group(group);
        int room = group < 0 ? rootRoom() : room(group);
        RowWindow moved = later ? window.later(room) : window.earlier(room);
        if (group < 0)
        {
            root = moved;
            closeOutside();
        }
        else
        {
            open.put(Integer.valueOf(group), moved);
        }
        return later ? window.end() : window.start() - 1;
    }

    /** The groups leave half of the rows to the issues. */
    private int rootRoom()
    {
        return list.flat() ? ROWS : ROWS / 2;
    }

    private int room(int group)
    {
        int used = root.size();
        for (Map.Entry<Integer, RowWindow> other : open.entrySet())
        {
            used += other.getKey().intValue() != group ? other.getValue().size() : 0;
        }
        return Math.max(LEAST, ROWS - used);
    }

    private void closeOutside()
    {
        open.keySet().removeIf(group -> !root.contains(group.intValue()));
    }
}
