/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.scope.LocalChanges.Problem;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;

/**
 * The files the user changed.
 *
 * @param calculated {@code false} until git was asked for the first time after a start or a checkout
 * @param problem why git could not tell the changes, or {@code null}
 * @param scope the changed files with those that have unsaved changes; unknown until they are calculated and when
 *     there is a problem. Not {@code null}
 * @param edited when there is a problem, the modules with unsaved changes and those changed in this session, deleted
 *     ones included; otherwise empty, not {@code null}
 * @param modules the number of changed modules; when the changes are not known, only of the edited ones
 * @param analysed how many of them are analysed live, or would be if live analysis was on
 * @param chosen the changed modules that are analysed live, or would be if live analysis was on, not {@code null}
 * @param skipped the other changed modules that were not deleted: there are too many, or the text cannot be read. Not
 *     {@code null}
 */
public record ChangesState(boolean calculated, Problem problem, ChangeScope scope, Set<String> edited, int modules,
    int analysed, Set<String> chosen, Set<String> skipped)
{
    static final ChangesState CALCULATING =
        new ChangesState(false, null, ChangeScope.unknown(), Set.of(), 0, 0, Set.of(), Set.of());

    /** Requires the scope and copies the sets. */
    public ChangesState
    {
        Objects.requireNonNull(scope);
        edited = Set.copyOf(edited);
        chosen = Set.copyOf(chosen);
        skipped = Set.copyOf(skipped);
    }

    /**
     * @return the number of changed modules left out of the live analysis because there are too many
     */
    public int leftOut()
    {
        return modules - analysed;
    }
}
