/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * The part of a long list that has rows. A row before it and a row after it stand for the rest and are there only when
 * there is a rest.
 *
 * @param start the index of the first element with a row
 * @param end the index after the last one
 * @param count the number of all elements
 */
public record RowWindow(int start, int end, int count)
{
    /** Stands for the elements before the window. */
    public static final int EARLIER = -1;

    /** Stands for the elements after the window. */
    public static final int LATER = -2;

    /** The most elements a window begins with, unless all of them have room. */
    static final int PAGE = 1000;

    /** The most elements a window grows by beyond a wanted one. */
    private static final int MARGIN = 100;

    /** All elements. */
    static RowWindow whole(int count)
    {
        return new RowWindow(0, count, count);
    }

    /** Only the row that stands for the rest. */
    static RowWindow none(int count)
    {
        return new RowWindow(0, 0, count);
    }

    /**
     * @param count the number of elements
     * @param room the most elements that may get rows
     * @return the beginning of the list, or the whole list when there is room for it
     */
    static RowWindow first(int count, int room)
    {
        return around(0, count, room);
    }

    /** The surroundings of an element, or the whole list when there is room for it. */
    static RowWindow around(int element, int count, int room)
    {
        return around(element, element, count, room);
    }

    private static RowWindow around(int first, int last, int count, int room)
    {
        if (count <= room)
        {
            return whole(count);
        }
        if (room <= 0)
        {
            return none(count);
        }
        int span = last - first + 1;
        int size = Math.min(room, Math.max(PAGE, span));
        int from = Math.clamp(first - (size - span + 1) / 2L, 0, count - size);
        return new RowWindow(from, from + size, count);
    }

    /** A window with an element: this one, this one made longer, or another one when there is no room for that. */
    RowWindow including(int element, int room)
    {
        return including(element, element, room);
    }

    /** The same for two elements. The first one wins when there is no room for both and all between them. */
    RowWindow including(int first, int second, int room)
    {
        if (contains(first) && contains(second))
        {
            return this;
        }
        int low = Math.min(first, second);
        int high = Math.max(first, second);
        if (high - low >= room)
        {
            return first == second ? around(first, count, room) : including(first, room);
        }
        int from = Math.min(start, low);
        int to = Math.max(end, high + 1);
        if (size() == 0 || to - from > room)
        {
            return around(low, high, count, room);
        }
        if (from < start)
        {
            from = Math.max(0, from - Math.min(MARGIN, room - (to - from)));
        }
        if (to > end)
        {
            to = Math.min(count, to + Math.min(MARGIN, room - (to - from)));
        }
        return new RowWindow(from, to, count);
    }

    /** Shows more elements after the window; the first ones leave it when there is no room for all. */
    RowWindow later(int room)
    {
        if (size() == 0)
        {
            return first(count, room);
        }
        int to = Math.min(count, end + step(room));
        return new RowWindow(Math.max(start, to - room), to, count);
    }

    /** Shows more elements before the window; the last ones leave it when there is no room for all. */
    RowWindow earlier(int room)
    {
        int from = Math.max(0, start - step(room));
        return new RowWindow(from, Math.min(end, from + room), count);
    }

    /** Half of the room, so that the rows next to the new ones stay. */
    private static int step(int room)
    {
        return Math.max(1, room / 2);
    }

    /** The same place after the number of elements changed. A window that reached the end still does if it can. */
    RowWindow resized(int newCount, int room)
    {
        if (room <= 0)
        {
            return none(newCount);
        }
        int added = end == count ? Math.max(0, newCount - count) : 0;
        int size = Math.min(room, end - start + added);
        int from = Math.min(start, Math.max(0, newCount - size));
        return new RowWindow(from, Math.min(newCount, from + size), newCount);
    }

    /** The number of elements with a row. */
    int size()
    {
        return end - start;
    }

    /**
     * @return the number of rows, with those that stand for the rest
     */
    public int rows()
    {
        return before() + size() + (end < count ? 1 : 0);
    }

    private int before()
    {
        return start > 0 ? 1 : 0;
    }

    /**
     * @param element the index of an element
     * @return whether it has a row
     */
    public boolean contains(int element)
    {
        return element >= start && element < end;
    }

    /**
     * @param element the index of an element, {@link #EARLIER} or {@link #LATER}
     * @return the index of its row, {@code -1} when it has none
     */
    public int row(int element)
    {
        if (element == EARLIER)
        {
            return start > 0 ? 0 : -1;
        }
        if (element == LATER)
        {
            return end < count ? rows() - 1 : -1;
        }
        return contains(element) ? element - start + before() : -1;
    }

    /**
     * @param row the index of a row
     * @return the index of the element it shows, {@link #EARLIER} or {@link #LATER}
     */
    public int at(int row)
    {
        if (row < before())
        {
            return EARLIER;
        }
        int element = start + row - before();
        return element >= end && end < count ? LATER : element;
    }

    /**
     * @param element what {@link #at(int)} returned
     * @return the element itself, or the one next to a row that stands for the rest; negative when there is none
     */
    public int neighbour(int element)
    {
        return switch (element)
        {
            case EARLIER -> start;
            case LATER -> end - 1;
            default -> element;
        };
    }

    /**
     * @param element {@link #EARLIER} or {@link #LATER}
     * @return the text of the row that stands for the rest, never {@code null}
     */
    public String text(int element)
    {
        return element == EARLIER
            ? IssuesMessages.format(IssuesMessages.List_Earlier, IssuesMessages.grouped(start))
            : IssuesMessages.format(IssuesMessages.List_Later, IssuesMessages.grouped(count - end));
    }
}
