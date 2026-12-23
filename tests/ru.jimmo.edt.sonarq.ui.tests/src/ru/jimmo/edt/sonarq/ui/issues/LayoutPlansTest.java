/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import ru.jimmo.edt.sonarq.ui.issues.ColumnPlan.Column;
import ru.jimmo.edt.sonarq.ui.issues.FilterPlan.ChipForm;
import ru.jimmo.edt.sonarq.ui.issues.HeaderPlan.StateForm;

/** The view gives up its parts in a fixed order when it gets narrower. */
public class LayoutPlansTest
{
    private static final ColumnPlan.Needs COLUMNS = new ColumnPlan.Needs(260, 100, 32, 80, 210);

    private static final HeaderPlan.Needs HEADER = new HeaderPlan.Needs(100, 280, 420, 60, 23, 200, 70);

    private static final FilterPlan.Needs FILTER = new FilterPlan.Needs(430, 560, 330);

    @Test
    public void theRuleGoesFirstThenTheOriginBecomesAnIcon()
    {
        ColumnPlan wide = ColumnPlan.compute(1100, Grouping.MODULE, COLUMNS);
        assertEquals(new ColumnPlan(710, 0, 100, false, 80, 210), wide);
        ColumnPlan narrow = ColumnPlan.compute(580, Grouping.MODULE, COLUMNS);
        assertEquals(new ColumnPlan(400, 0, 100, false, 80, 0), narrow);
        ColumnPlan tiny = ColumnPlan.compute(350, Grouping.MODULE, COLUMNS);
        assertEquals(new ColumnPlan(238, 0, 32, true, 80, 0), tiny);
    }

    @Test
    public void theMessageAlwaysGetsTheMostSpace()
    {
        for (Grouping grouping : Grouping.values())
        {
            for (int width = 200; width <= 2000; width += 10)
            {
                ColumnPlan plan = ColumnPlan.compute(width, grouping, COLUMNS);
                String at = grouping + " " + width;
                assertEquals(at, width,
                    plan.message() + plan.module() + plan.origin() + plan.line() + plan.rule());
                assertTrue(at, plan.message() >= Math.max(plan.module(), Math.max(plan.origin(),
                    Math.max(plan.line(), plan.rule()))));
            }
        }
    }

    @Test
    public void duringAResizeEveryColumnStays()
    {
        ColumnPlan wide = ColumnPlan.compute(1600, Grouping.NONE, COLUMNS);
        for (int width = 1600; width >= 300; width -= 10)
        {
            ColumnPlan plan = wide.resized(width);
            assertEquals(wide.columns(), plan.columns());
            assertEquals(width, plan.message() + plan.module() + plan.origin() + plan.line() + plan.rule());
        }
    }

    @Test
    public void aColumnDoesNotRepeatTheTitleOfTheGroup()
    {
        assertEquals(0, ColumnPlan.compute(1600, Grouping.MODULE, COLUMNS).module());
        assertEquals(0, ColumnPlan.compute(1600, Grouping.RULE, COLUMNS).rule());
        assertEquals(260, ColumnPlan.compute(1600, Grouping.RULE, COLUMNS).module());
        assertEquals(210, ColumnPlan.compute(1600, Grouping.NONE, COLUMNS).rule());
    }

    @Test
    public void theHeaderShortensTheStateFirstThenTheButtonsThenTheNames()
    {
        assertEquals(new HeaderPlan(100, 280, StateForm.LONG, false), HeaderPlan.compute(1000, HEADER));
        assertEquals(new HeaderPlan(100, 280, StateForm.SHORT, false), HeaderPlan.compute(700, HEADER));
        assertEquals(new HeaderPlan(100, 280, StateForm.SHORT, true), HeaderPlan.compute(570, HEADER));
        HeaderPlan cut = HeaderPlan.compute(400, HEADER);
        assertEquals(new HeaderPlan(100, 170, StateForm.SHORT, true), cut);
        assertEquals(StateForm.DOT, HeaderPlan.compute(300, HEADER).state());
    }

    @Test
    public void theHeaderNeverOverflows()
    {
        for (int width = 100; width <= 1500; width += 10)
        {
            HeaderPlan plan = HeaderPlan.compute(width, HEADER);
            int state = switch (plan.state())
            {
                case LONG -> HEADER.longState();
                case SHORT -> HEADER.shortState();
                case DOT -> HEADER.dot();
            };
            int used = plan.project() + plan.scope() + state
                + (plan.buttonsAsIcons() ? HEADER.icons() : HEADER.buttons());
            assertTrue(width + ": " + plan, used <= width);
        }
    }

    @Test
    public void theTextOfARunHasNoSayInTheFormOfTheButtons()
    {
        assertEquals(new HeaderPlan(100, 280, StateForm.LONG, false), HeaderPlan.running(1000, HEADER, 150));
        assertEquals(new HeaderPlan(100, 280, StateForm.SHORT, false), HeaderPlan.running(800, HEADER, 150));
        assertEquals("the widest text would not fit beside the words",
            new HeaderPlan(100, 280, StateForm.SHORT, true), HeaderPlan.running(700, HEADER, 150));
        assertEquals("the full text may still fit beside the icons",
            new HeaderPlan(100, 280, StateForm.LONG, true), HeaderPlan.running(1000, HEADER, 500));
        assertEquals(StateForm.DOT, HeaderPlan.running(300, HEADER, 150).state());
    }

    @Test
    public void theFilterLosesNamesBeforeTheSearchGetsShort()
    {
        assertEquals(new FilterPlan(1, false, ChipForm.NAMES, 250), FilterPlan.compute(1400, FILTER));
        assertEquals(new FilterPlan(1, false, ChipForm.COUNTS, 240), FilterPlan.compute(1000, FILTER));
        assertEquals(new FilterPlan(2, false, ChipForm.NAMES, 190), FilterPlan.compute(750, FILTER));
        assertEquals(new FilterPlan(2, false, ChipForm.COUNTS, 240), FilterPlan.compute(570, FILTER));
        FilterPlan tiny = FilterPlan.compute(400, FILTER);
        assertEquals(new FilterPlan(3, true, ChipForm.COUNTS, 400), tiny);
        assertFalse(FilterPlan.compute(430, FILTER).shortTabs());
        assertEquals(ChipForm.COUNTS, FilterPlan.compute(330, FILTER).chips());
        assertEquals("the counts go last", new FilterPlan(3, true, ChipForm.ICONS, 329),
            FilterPlan.compute(329, FILTER));
    }

    @Test
    public void onlyColumnsWithAWidthExist()
    {
        assertEquals(List.of(Column.MESSAGE, Column.ORIGIN, Column.LINE, Column.RULE),
            ColumnPlan.compute(1100, Grouping.MODULE, COLUMNS).columns());
        assertEquals(List.of(Column.values()), ColumnPlan.compute(1600, Grouping.NONE, COLUMNS).columns());
        for (int width = 200; width <= 1800; width += 10)
        {
            for (Grouping grouping : Grouping.values())
            {
                ColumnPlan plan = ColumnPlan.compute(width, grouping, COLUMNS);
                assertTrue(plan.columns().stream().allMatch(column -> plan.width(column) > 0));
                assertEquals(width, plan.columns().stream().mapToInt(plan::width).sum());
            }
        }
    }

    private static GroupLine line(String title, String detail, int right)
    {
        IssueGroup group = new IssueGroup("key", title, detail, "", Samples.orders().issues(), true);
        return GroupLine.compute(group, 10, right, text -> 2 * text.length(), String::length);
    }

    @Test
    public void theTitleOfAGroupGoesOnUntilItsNumber()
    {
        assertEquals(List.of(new GroupLine.Part(GroupLine.Role.TITLE, "Склад", 10, 10),
            new GroupLine.Part(GroupLine.Role.NOTE, "Stock", 28, 5),
            new GroupLine.Part(GroupLine.Role.NOTE, "4", 41, 1)), line("Склад", "Stock", 100).parts());
        assertEquals("the detail is cut first", List.of("Склад", "St\u2026", "4"),
            line("Склад", "Stock", 48).parts().stream().map(GroupLine.Part::text).toList());
        for (int right = 28; right < 80; right++)
        {
            GroupLine.Part count = line("Общий модуль Склад", "Stock", right).parts().getLast();
            assertEquals("4", count.text());
            assertTrue(right + ": " + count, count.x() + count.width() <= right);
        }
    }

    @Test
    public void aCellDrawsOnlyTheTextsItTouches()
    {
        GroupLine line = line("Склад", "Stock", 100);
        assertEquals("a title goes on in the next cell", List.of("Склад"), touching(line, 0, 15));
        assertEquals(List.of("Склад", "Stock"), touching(line, 15, 30));
        assertEquals("the edges are not a part of the cell", List.of(), touching(line, 20, 28));
        assertEquals(List.of("Stock", "4"), touching(line, 30, 100));
    }

    private static List<String> touching(GroupLine line, int left, int right)
    {
        return line.touching(left, right).stream().map(GroupLine.Part::text).toList();
    }

    @Test
    public void aLongTextIsCutWithAnEllipsis()
    {
        assertEquals("Склад", TextCut.cut("Склад", 5, String::length));
        assertEquals("Скл\u2026", TextCut.cut("Склад и остатки", 4, String::length));
        assertEquals("Склад\u2026", TextCut.cut("Склад и остатки", 7, String::length));
        assertEquals("\u2026", TextCut.cut("Склад", 1, String::length));
        assertEquals("", TextCut.cut("Склад", 0, String::length));
    }
}
