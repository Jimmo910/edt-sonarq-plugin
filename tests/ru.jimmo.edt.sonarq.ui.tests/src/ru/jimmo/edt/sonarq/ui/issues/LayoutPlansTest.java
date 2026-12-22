/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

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
    public void theFilterLosesNamesBeforeTheSearchGetsShort()
    {
        assertEquals(new FilterPlan(1, false, false, 250), FilterPlan.compute(1400, FILTER));
        assertEquals(new FilterPlan(1, false, true, 240), FilterPlan.compute(1000, FILTER));
        assertEquals(new FilterPlan(2, false, false, 190), FilterPlan.compute(750, FILTER));
        assertEquals(new FilterPlan(2, false, true, 240), FilterPlan.compute(570, FILTER));
        FilterPlan tiny = FilterPlan.compute(400, FILTER);
        assertEquals(new FilterPlan(3, true, true, 400), tiny);
        assertFalse(FilterPlan.compute(430, FILTER).shortTabs());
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
