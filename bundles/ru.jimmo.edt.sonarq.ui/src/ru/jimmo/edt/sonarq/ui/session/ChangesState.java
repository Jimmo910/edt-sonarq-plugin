/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.scope.LocalChanges.Problem;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;

/**
 * The files the user changed.
 *
 * @param calculated {@code false} until git was asked for the first time after a start or a checkout
 * @param problem why git could not tell the changes, or {@code null}
 * @param scope the changed files with those that have unsaved changes; unknown until they are calculated and when
 *     there is a problem. Not {@code null}
 * @param modules the number of changed modules; when the changes are not known, only of those with unsaved changes
 * @param analysed how many of them are analysed live, or would be if live analysis was on
 */
public record ChangesState(boolean calculated, Problem problem, ChangeScope scope, int modules, int analysed)
{
    static final ChangesState CALCULATING = new ChangesState(false, null, ChangeScope.unknown(), 0, 0);

    /** Requires the scope. */
    public ChangesState
    {
        Objects.requireNonNull(scope);
    }

    /**
     * @return the number of changed modules left out of the live analysis because there are too many
     */
    public int leftOut()
    {
        return modules - analysed;
    }
}
