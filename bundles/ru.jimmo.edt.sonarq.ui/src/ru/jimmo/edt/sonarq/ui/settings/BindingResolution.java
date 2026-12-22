/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import ru.jimmo.edt.sonarq.core.binding.BindingProposal;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;

/**
 * The SonarQube binding to use for an EDT project and where it comes from.
 *
 * @param source where the binding comes from, not {@code null}
 * @param binding the binding, not {@code null}, not configured for {@link Source#UNRESOLVED}
 * @param proposal the result of the search, {@code null} when a stored binding made it unnecessary
 */
public record BindingResolution(Source source, ProjectBinding binding, BindingProposal proposal)
{
    /** Where a binding comes from. */
    public enum Source
    {
        /** Set by the user in the project. */
        PROJECT,
        /** Found automatically earlier and stored in the workspace. */
        WORKSPACE,
        /** Found just now. */
        FOUND,
        /** There is no binding; the proposal has the candidates to choose from, if any. */
        UNRESOLVED
    }
}
