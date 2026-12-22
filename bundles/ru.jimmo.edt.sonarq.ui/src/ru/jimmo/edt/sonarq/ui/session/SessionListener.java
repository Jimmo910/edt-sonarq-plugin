/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;

/** Gets every published state of a session, in order. */
@FunctionalInterface
public interface SessionListener
{
    /**
     * Called on a background thread that also does the work of the session, so it must return quickly.
     *
     * @param state the state, not {@code null}
     * @param issues the issues, not {@code null}
     */
    void sessionChanged(SessionState state, ProjectIssuesSnapshot issues);
}
