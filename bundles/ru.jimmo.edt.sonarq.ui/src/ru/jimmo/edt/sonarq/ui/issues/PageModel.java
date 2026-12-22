/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.List;

/**
 * A page shown instead of the list.
 *
 * @param title what is going on, not {@code null}
 * @param lines the explanation, not {@code null}
 * @param steps what has to be set up, not {@code null}
 * @param progress the progress to show, or {@code null}
 * @param actions what the user can do, not {@code null}
 * @param withHeader whether the header stays visible
 * @param withFilter whether the tabs and the filter stay visible
 */
public record PageModel(String title, List<String> lines, List<Step> steps, RefreshProgress progress,
    List<ViewAction> actions, boolean withHeader, boolean withFilter)
{
    /**
     * One thing to set up.
     *
     * @param name what it is, not {@code null}
     * @param value its current value, not {@code null}
     */
    public record Step(String name, String value)
    {
    }

    /** Copies the lists. */
    public PageModel
    {
        lines = List.copyOf(lines);
        steps = List.copyOf(steps);
        actions = List.copyOf(actions);
    }

    /** A page instead of the whole view: there is nothing to refresh yet. */
    static PageModel whole(String title, List<String> lines, ViewAction... actions)
    {
        return new PageModel(title, lines, List.of(), null, List.of(actions), false, false);
    }

    /** A page below the header: there are no issues to choose from. */
    static PageModel belowHeader(String title, List<String> lines, ViewAction... actions)
    {
        return new PageModel(title, lines, List.of(), null, List.of(actions), true, false);
    }

    /** A page instead of the rows of one tab. */
    static PageModel insteadOfRows(String title, List<String> lines, ViewAction... actions)
    {
        return new PageModel(title, lines, List.of(), null, List.of(actions), true, true);
    }

    PageModel withSteps(List<Step> newSteps)
    {
        return new PageModel(title, lines, newSteps, progress, actions, withHeader, withFilter);
    }

    PageModel withProgress(RefreshProgress newProgress)
    {
        return new PageModel(title, lines, steps, newProgress, actions, withHeader, withFilter);
    }
}
