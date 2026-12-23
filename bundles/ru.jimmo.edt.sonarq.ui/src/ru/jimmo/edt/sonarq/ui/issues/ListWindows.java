/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import ru.jimmo.edt.sonarq.ui.issues.IssueList.Position;

/**
 * Decides which groups and issues of a list get rows. A native tree needs tens of seconds to create or to remove tens
 * of thousands of rows, even a virtual one on Windows. A short list gets all of its rows. In a long one the top level
 * and every expanded group have a {@link RowWindow}. The top level gets at most {@link RowWindow#PAGE} groups, and all
 * rows below them, with those that stand for a rest, are at most {@link #ROWS}. An expanded group without room has only
 * the row that shows more; using it takes the room from other groups.
 */
public final class ListWindows
{
    /** The number of issues of a short list, and the most rows for the issues of a long one. */
    static final int ROWS = 2000;

    /** The room that a group with a wanted issue always gets. */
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
                boolean whole = window.size() == window.count() && group.issues().size() <= next.free(i);
                next.open.put(Integer.valueOf(i), whole ? RowWindow.whole(group.issues().size())
                    : window.resized(group.issues().size(), next.room(i)));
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
     * Gives rows to the issues of a group that is being expanded, as many as there is room for. The other groups keep
     * theirs.
     *
     * @param group the index of the group
     */
    public void open(int group)
    {
        if (!complete && group(group) == null)
        {
            open.put(Integer.valueOf(group), completed(group, RowWindow.first(count(group), room(group))));
        }
    }

    /**
     * Takes the rows of the issues of all folded groups away.
     *
     * @param now the list with the present expansion of the same groups, not {@code null}
     */
    public void closeFolded(IssueList now)
    {
        open.keySet().removeIf(group -> !now.groups().get(group.intValue()).expanded());
    }

    /**
     * @return a copy of the windows of the groups by the index of the group, for {@link #changedSince}, never
     *     {@code null}
     */
    public Map<Integer, RowWindow> openGroups()
    {
        return Map.copyOf(open);
    }

    /**
     * @param before what {@link #openGroups()} returned earlier, not {@code null}
     * @return the groups at the top level whose windows are different now, never {@code null}
     */
    public List<Integer> changedSince(Map<Integer, RowWindow> before)
    {
        List<Integer> changed = new ArrayList<>();
        for (int i = root.start(); !list.flat() && i < root.end(); i++)
        {
            Integer group = Integer.valueOf(i);
            if (!Objects.equals(before.get(group), open.get(group)))
            {
                changed.add(group);
            }
        }
        return changed;
    }

    /**
     * Gives rows to two issues, and to their groups. When there is no room for both and all between them, only the first
     * one is sure to get its row.
     *
     * @param first the place of an issue, or of a group when its row is negative; {@code null} for none
     * @param second the other place, {@code null} for none
     */
    public void reveal(Position first, Position second)
    {
        if (complete || first == null && second == null)
        {
            return;
        }
        Position main = first != null ? first : second;
        Position other = second != null ? second : main;
        if (list.flat())
        {
            root = root.including(main.row(), other.row(), rootRoom());
            return;
        }
        root = root.including(main.group(), other.group(), rootRoom());
        closeOutside();
        if (main.group() == other.group() && main.row() >= 0 && other.row() >= 0)
        {
            reveal(main.group(), main.row(), other.row(), null);
            return;
        }
        if (main.row() >= 0)
        {
            reveal(main.group(), main.row(), main.row(), other);
        }
        if (other.row() >= 0 && root.contains(other.group()))
        {
            reveal(other.group(), other.row(), other.row(), main);
        }
    }

    private void reveal(int group, int first, int second, Position keep)
    {
        RowWindow window = group(group);
        if (window == null || !window.contains(first) || !window.contains(second))
        {
            makeRoom(group, Math.abs(second - first) + 1, keep);
            RowWindow before = window != null ? window : RowWindow.none(count(group));
            open.put(Integer.valueOf(group), completed(group, before.including(first, second, room(group))));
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
     * Shows more of a list that has a rest. Other groups may lose their rows for it.
     *
     * @param group the index of a group with rows, negative for the top level
     * @param later whether to go on after the window, else before it
     * @return the index of the new element next to the old ones
     */
    public int page(int group, boolean later)
    {
        if (group >= 0)
        {
            makeRoom(group, 1, null);
        }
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
            open.put(Integer.valueOf(group), completed(group, moved));
        }
        return later ? window.end() : window.start() - 1;
    }

    /** The groups leave half of the rows to the issues. */
    private int rootRoom()
    {
        return list.flat() ? ROWS : ROWS / 2;
    }

    private int count(int group)
    {
        return list.groups().get(group).issues().size();
    }

    /** The rows a group may have. Every other group at the top level has at least one, so there is always one left. */
    private int free(int group)
    {
        int used = root.size() - 1;
        for (Map.Entry<Integer, RowWindow> other : open.entrySet())
        {
            used += other.getKey().intValue() != group ? other.getValue().rows() - 1 : 0;
        }
        return ROWS - used;
    }

    /** The issues of a group that may have rows, when two more rows stand for the rest. */
    private int room(int group)
    {
        return free(group) - 2;
    }

    /** The whole group instead of a window of it when there is room without the rows that stand for the rest. */
    private RowWindow completed(int group, RowWindow window)
    {
        return count(group) <= free(group) ? RowWindow.whole(count(group)) : window;
    }

    /**
     * Takes rows from other groups, from the farthest first, until there is room for the wanted number of issues. The
     * one to keep loses its rows last, and never the wanted issue.
     */
    private void makeRoom(int group, int wanted, Position keep)
    {
        int enough = Math.min(count(group), Math.max(wanted, RowWindow.PAGE / 2));
        List<Integer> others = new ArrayList<>(open.keySet());
        others.removeIf(other -> other.intValue() == group || keep != null && other.intValue() == keep.group());
        others.sort(Comparator.comparingInt((Integer other) -> -Math.abs(other.intValue() - group)));
        for (Integer other : others)
        {
            if (room(group) >= enough)
            {
                return;
            }
            open.put(other, RowWindow.none(count(other.intValue())));
        }
        if (keep != null && keep.group() != group && open.containsKey(Integer.valueOf(keep.group()))
            && room(group) < Math.min(count(group), LEAST))
        {
            open.put(Integer.valueOf(keep.group()),
                RowWindow.around(Math.max(0, keep.row()), count(keep.group()), LEAST));
        }
    }

    /** The number of rows in the tree when every expanded group is open. */
    int rows()
    {
        int rows = root.rows();
        for (int i = root.start(); !list.flat() && i < root.end(); i++)
        {
            RowWindow window = group(i);
            rows += window != null ? window.rows() : 1;
        }
        return rows;
    }

    private void closeOutside()
    {
        open.keySet().removeIf(group -> !root.contains(group.intValue()));
    }
}
