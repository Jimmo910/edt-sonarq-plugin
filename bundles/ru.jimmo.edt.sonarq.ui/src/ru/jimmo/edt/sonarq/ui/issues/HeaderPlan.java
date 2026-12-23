/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.function.ToIntFunction;
import java.util.stream.Stream;

/**
 * The layout of the header. When the space runs out, the state gets shorter first, then the buttons become icons,
 * then the names are cut, and at last only the dot remains of the state. While a load or a check runs, the buttons do
 * not move with the progress, see {@link #running}.
 *
 * @param project the width of the project selector
 * @param scope the width of the branch selector
 * @param state what remains of the state, not {@code null}
 * @param buttonsAsIcons whether the buttons have no text
 */
public record HeaderPlan(int project, int scope, StateForm state, boolean buttonsAsIcons)
{
    private static final int MIN_PROJECT = 90;

    private static final int MIN_SCOPE = 130;

    /** A number as wide as a count of modules or of issues gets. */
    private static final int LARGE_COUNT = 88_888;

    /** The forms of the state. */
    public enum StateForm
    {
        /** The full sentence. */
        LONG,
        /** The time only. */
        SHORT,
        /** The coloured dot with a tooltip. */
        DOT
    }

    /**
     * The widths the texts need, with the gaps after them.
     *
     * @param project the project selector
     * @param scope the branch selector, {@code 0} when there is none
     * @param longState the state in full
     * @param shortState the short state
     * @param dot the dot only
     * @param buttons the buttons with their texts
     * @param icons the buttons without texts
     */
    public record Needs(int project, int scope, int longState, int shortState, int dot, int buttons, int icons)
    {
    }

    /**
     * @param width the width of the header without its margins
     * @param needs the widths the texts need, not {@code null}
     * @return the layout, never {@code null}
     */
    public static HeaderPlan compute(int width, Needs needs)
    {
        int names = needs.project() + needs.scope();
        if (names + needs.longState() + needs.buttons() <= width)
        {
            return new HeaderPlan(needs.project(), needs.scope(), StateForm.LONG, false);
        }
        if (names + needs.shortState() + needs.buttons() <= width)
        {
            return new HeaderPlan(needs.project(), needs.scope(), StateForm.SHORT, false);
        }
        int forNames = width - needs.shortState() - needs.icons();
        int smallest = Math.min(MIN_PROJECT, needs.project()) + Math.min(MIN_SCOPE, needs.scope());
        if (forNames >= smallest)
        {
            return cut(forNames, needs, StateForm.SHORT);
        }
        return cut(width - needs.dot() - needs.icons(), needs, StateForm.DOT);
    }

    /**
     * The layout while a load or a check runs. Its text changes all the time, so it has no say in the form of the
     * buttons and in the widths of the names: they follow from the widest short state the run can show. Only the choice
     * between the full and the short state follows the text.
     *
     * @param width the width of the header without its margins
     * @param needs the widths the texts need now, not {@code null}
     * @param widest the width of the widest short state, with the gap after it
     * @return the layout, never {@code null}
     */
    public static HeaderPlan running(int width, Needs needs, int widest)
    {
        HeaderPlan steady = compute(width, new Needs(needs.project(), needs.scope(), widest, widest, needs.dot(),
            needs.buttons(), needs.icons()));
        if (steady.state() == StateForm.DOT)
        {
            return steady;
        }
        int buttons = steady.buttonsAsIcons() ? needs.icons() : needs.buttons();
        boolean full = steady.project() + steady.scope() + needs.longState() + buttons <= width;
        return new HeaderPlan(steady.project(), steady.scope(), full ? StateForm.LONG : StateForm.SHORT,
            steady.buttonsAsIcons());
    }

    /**
     * @param measure the width of a text, not {@code null}
     * @return the width of the widest short state a load or a check can show
     */
    public static int widestRunningState(ToIntFunction<String> measure)
    {
        return Stream.of(IssuesMessages.State_Checking, IssuesMessages.State_ListingShort,
            IssuesMessages.State_Stopping, IssuesMessages.State_Loading, IssuesMessages.State_LoadingBranchShort,
            IssuesMessages.format(IssuesMessages.State_LoadingRequest, LARGE_COUNT),
            IssuesMessages.format(IssuesMessages.State_LoadingShort, LARGE_COUNT, LARGE_COUNT))
            .mapToInt(measure)
            .max()
            .orElse(0);
    }

    /** The longer name is cut first. */
    private static HeaderPlan cut(int width, Needs needs, StateForm state)
    {
        int available = Math.max(0, width);
        int project = needs.project();
        int scope = needs.scope();
        if (project + scope > available)
        {
            scope = Math.min(scope, Math.max(available - project, available * 3 / 5));
            project = Math.min(project, available - scope);
        }
        return new HeaderPlan(project, scope, state, true);
    }
}
