/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.issues.IssueList.Position;

/** Tests for {@link ListWindows} and {@link RowWindow}. */
public class ListWindowsTest
{
    private static final MergedIssue ISSUE = Samples.server(Samples.ORDERS, SonarSeverity.MAJOR, "Текст", 1, "Rule");

    /** A grouped list; a negative size stands for an expanded group. */
    private static IssueList grouped(int... sizes)
    {
        List<IssueGroup> groups = new ArrayList<>();
        int shown = 0;
        for (int i = 0; i < sizes.length; i++)
        {
            int size = Math.abs(sizes[i]);
            shown += size;
            groups.add(new IssueGroup("key" + i, "title", "", "", Collections.nCopies(size, ISSUE), sizes[i] < 0));
        }
        return new IssueList(Grouping.RULE, false, groups, shown);
    }

    private static IssueList flat(int size)
    {
        return new IssueList(Grouping.NONE, true,
            List.of(new IssueGroup("all", "title", "", "", Collections.nCopies(size, ISSUE), true)), size);
    }

    private static int[] sizes(int groups, int size)
    {
        int[] sizes = new int[groups];
        Arrays.fill(sizes, size);
        return sizes;
    }

    @Test
    public void aShortListHasAllRowsAndNothingElse()
    {
        ListWindows flat = new ListWindows(flat(ListWindows.ROWS));
        assertTrue(flat.complete());
        assertEquals(ListWindows.ROWS, flat.root().rows());
        ListWindows groups = new ListWindows(grouped(5, 1995));
        assertTrue(groups.complete());
        assertEquals(2, groups.root().rows());
        assertEquals("folded groups have their rows too", 1995, groups.group(1).rows());
        assertEquals(0, new ListWindows(IssueList.EMPTY).root().rows());
    }

    @Test
    public void theRowsAndTheElementsOfAWindowMatch()
    {
        for (RowWindow window : List.of(new RowWindow(0, 5, 5), new RowWindow(0, 5, 9), new RowWindow(4, 9, 9),
            new RowWindow(2, 6, 9)))
        {
            int elements = 0;
            for (int row = 0; row < window.rows(); row++)
            {
                int element = window.at(row);
                if (element >= 0)
                {
                    assertEquals(window + " " + row, row, window.row(element));
                    elements++;
                }
            }
            assertEquals(window.size(), elements);
            assertEquals(window.start() > 0, window.at(0) == RowWindow.EARLIER);
            assertEquals(window.end() < window.count(), window.at(window.rows() - 1) == RowWindow.LATER);
            assertEquals(window.start(), window.neighbour(RowWindow.EARLIER));
            assertEquals(window.end() - 1, window.neighbour(RowWindow.LATER));
            assertEquals(-1, window.row(window.end()));
            assertEquals(-1, window.row(window.start() - 1));
        }
    }

    @Test
    public void pagesGoThroughTheWholeListAndBack()
    {
        ListWindows windows = new ListWindows(flat(50_000));
        assertEquals(new RowWindow(0, 1000, 50_000), windows.root());
        assertEquals(1000, windows.page(-1, true));
        assertEquals(new RowWindow(0, 2000, 50_000), windows.root());
        assertEquals(2000, windows.page(-1, true));
        assertEquals("the rows before the new ones stay", new RowWindow(1000, 3000, 50_000), windows.root());
        while (windows.root().end() < 50_000)
        {
            int first = windows.page(-1, true);
            assertTrue(windows.root().contains(first) && windows.root().contains(first - 1));
            assertTrue(windows.root().size() <= ListWindows.ROWS);
        }
        while (windows.root().start() > 0)
        {
            int last = windows.page(-1, false);
            assertTrue(windows.root().contains(last) && windows.root().contains(last + 1));
            assertTrue(windows.root().size() <= ListWindows.ROWS);
        }
    }

    @Test
    public void aFarIssueGetsAWindowAroundIt()
    {
        ListWindows windows = new ListWindows(flat(50_000));
        windows.reveal(new Position(0, 30_000), null);
        assertEquals(new RowWindow(29_500, 30_500, 50_000), windows.root());
        windows.reveal(new Position(0, 49_999), null);
        assertEquals(new RowWindow(49_000, 50_000, 50_000), windows.root());
        windows.reveal(new Position(0, 48_950), null);
        assertEquals("a near one makes the window longer", new RowWindow(48_850, 50_000, 50_000), windows.root());
    }

    /** The most rows there can be: the groups, two rows for their rest, and everything below the groups. */
    private static void checkRows(ListWindows windows)
    {
        assertTrue("" + windows.rows(), windows.rows() <= RowWindow.PAGE + 2 + ListWindows.ROWS);
    }

    @Test
    public void theRowsOfManyLargeGroupsStayFew()
    {
        ListWindows windows = new ListWindows(grouped(sizes(100, -700)));
        assertFalse(windows.complete());
        assertNull("not open yet", windows.group(0));
        for (int i = 0; i < 100; i++)
        {
            windows.open(i);
        }
        checkRows(windows);
        assertEquals(700, windows.group(0).rows());
        assertEquals(700, windows.group(1).rows());
        assertEquals(RowWindow.none(700), windows.group(50));
        assertEquals("only the row that shows more", RowWindow.LATER, windows.group(50).at(0));

        assertEquals(0, windows.page(50, true));
        assertTrue("" + windows.group(50), windows.group(50).size() >= 500);
        assertEquals("the farthest group lost its rows", RowWindow.none(700), windows.group(0));
        checkRows(windows);

        int[] sizes = sizes(100, -700);
        sizes[50] = 700;
        windows.closeFolded(grouped(sizes));
        assertNull(windows.group(50));
    }

    @Test
    public void fiveHundredExpandedGroupsStayWithinTheLimit()
    {
        IssueList list = grouped(sizes(500, -100));
        ListWindows windows = new ListWindows(list);
        for (int i = 0; i < 500; i++)
        {
            windows.open(i);
        }
        checkRows(windows);
        for (int i = 0; i < 500; i += 7)
        {
            windows.page(i, true);
            checkRows(windows);
            windows.reveal(new Position(i, 99), new Position(499 - i, 50));
            checkRows(windows);
            assertTrue(windows.contains(new Position(i, 99)));
            assertTrue(windows.contains(new Position(499 - i, 50)));
            windows = windows.following(list);
            checkRows(windows);
            assertTrue(windows.contains(new Position(i, 99)));
        }
    }

    @Test
    public void aThousandExpandedGroupsLeaveRoomForAWantedIssue()
    {
        ListWindows windows = new ListWindows(grouped(sizes(3000, -3)));
        for (int i = 0; i < 1000; i++)
        {
            windows.open(i);
        }
        checkRows(windows);
        windows.reveal(new Position(999, 2), new Position(2, 1));
        assertTrue(windows.contains(new Position(999, 2)));
        assertTrue(windows.contains(new Position(2, 1)));
        checkRows(windows);
    }

    @Test
    public void theTopRowAndTheSelectionShareAWindowWhenTheyFit()
    {
        ListWindows windows = new ListWindows(flat(50_000));
        windows.page(-1, true);
        assertEquals(new RowWindow(0, 2000, 50_000), windows.root());
        ListWindows next = windows.following(flat(50_060));
        next.reveal(new Position(0, 2010), new Position(0, 60));
        assertTrue(next.contains(new Position(0, 2010)));
        assertTrue(next.contains(new Position(0, 60)));
        assertTrue(next.root().size() <= ListWindows.ROWS);

        next.reveal(new Position(0, 9000), new Position(0, 60));
        assertTrue("the first one wins", next.contains(new Position(0, 9000)));
        assertFalse(next.contains(new Position(0, 60)));

        ListWindows groups = new ListWindows(grouped(50_000, 10));
        groups.reveal(new Position(0, 7000), new Position(0, 5100));
        assertTrue(groups.contains(new Position(0, 7000)));
        assertTrue(groups.contains(new Position(0, 5100)));
        checkRows(groups);
    }

    @Test
    public void twoLargeGroupsKeepTheirAnchors()
    {
        ListWindows windows = new ListWindows(grouped(-5000, -5000, -5000));
        windows.open(2);
        windows.open(0);
        Position top = new Position(0, 4000);
        Position selection = new Position(1, 3000);
        windows.reveal(top, selection);
        assertTrue(windows.contains(top));
        assertTrue(windows.contains(selection));
        checkRows(windows);
    }

    @Test
    public void thousandsOfGroupsHaveAWindowToo()
    {
        ListWindows windows = new ListWindows(grouped(sizes(10_000, 3)));
        assertEquals(new RowWindow(0, 1000, 10_000), windows.root());
        windows.open(7);
        Position far = new Position(7000, 2);
        assertFalse(windows.contains(far));
        windows.reveal(far, null);
        assertTrue(windows.contains(far));
        assertEquals(new RowWindow(6500, 7500, 10_000), windows.root());
        assertNull("its group has no row any more", windows.group(7));
        assertEquals(7500, windows.page(-1, true));
        assertEquals(new RowWindow(7000, 8000, 10_000), windows.root());
        assertTrue(windows.contains(far));
        windows.page(-1, true);
        assertNull(windows.group(7000));
    }

    @Test
    public void newDataKeepsTheWindows()
    {
        ListWindows windows = new ListWindows(grouped(4000, -5000, -30, 40));
        windows.reveal(new Position(1, 3000), null);
        windows.open(2);
        RowWindow before = windows.group(1);

        ListWindows same = windows.following(grouped(4000, -4990, -35, 40));
        assertEquals(new RowWindow(before.start(), before.end(), 4990), same.group(1));
        assertEquals("a whole group stays whole", RowWindow.whole(35), same.group(2));
        assertNull(same.group(3));
        assertNull("a group that was folded", windows.following(grouped(4000, 5000, -30, 40)).group(1));
        assertEquals("a group that got shorter", new RowWindow(1100, 2100, 2100),
            windows.following(grouped(4000, -2100, -30, 40)).group(1));
        assertEquals("another kind of list", RowWindow.PAGE, windows.following(flat(9000)).root().size());
        assertTrue(windows.following(grouped(3, -4)).complete());
    }

    @Test
    public void aRowTellsHowManyAreLeft()
    {
        try (RussianTexts _ = new RussianTexts())
        {
            RowWindow window = new RowWindow(1500, 2000, 50_000);
            assertEquals("Показать предыдущие (ещё 1\u00a0500)", window.text(RowWindow.EARLIER));
            assertEquals("Показать следующие (ещё 48\u00a0000)", window.text(RowWindow.LATER));
        }
    }
}
