/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;

/**
 * What a session published at one moment. The issues belong to the binding and the scope of the state.
 *
 * @param state the state, not {@code null}
 * @param issues the issues, not {@code null}
 */
public record SessionContents(SessionState state, ProjectIssuesSnapshot issues)
{
    /** Rejects {@code null}. */
    public SessionContents
    {
        Objects.requireNonNull(state);
        Objects.requireNonNull(issues);
    }
}
