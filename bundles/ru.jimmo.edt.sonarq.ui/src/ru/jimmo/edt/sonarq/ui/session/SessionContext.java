/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.concurrent.Executor;

import ru.jimmo.edt.sonarq.core.state.ProjectIssues;

/**
 * What the parts of one session share.
 *
 * @param host the project, not {@code null}
 * @param scheduler the time and the threads, not {@code null}
 * @param lane the lane of the session, the only place where the parts are used, not {@code null}
 * @param background the slow work, not {@code null}
 * @param issues the issues of the project, not {@code null}
 * @param stateChanged to be called when anything the state of the session shows has changed, not {@code null}
 */
record SessionContext(SessionHost host, SessionScheduler scheduler, Executor lane, Background background,
    ProjectIssues issues, Runnable stateChanged)
{
    LaneTimer timer(Runnable action)
    {
        return new LaneTimer(scheduler, lane, action);
    }
}
