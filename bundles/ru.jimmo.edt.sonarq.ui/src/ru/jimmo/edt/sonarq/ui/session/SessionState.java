/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;

/**
 * Everything a view has to know about a project besides its issues.
 *
 * @param project the name of the workspace project, not {@code null}
 * @param serverUrl the address of the server, or {@code null} when it is not set
 * @param binding the connection with the SonarQube project, not {@code null}
 * @param scope the branch and the merge request, not {@code null}
 * @param list the state of the list of the server, not {@code null}
 * @param changes the files the user changed, not {@code null}
 * @param engine the state of the live analysis, not {@code null}
 * @param openFile the project-relative path of the module the user works in, or {@code null} when it was closed or is
 *     in another project
 */
public record SessionState(String project, String serverUrl, BindingState binding, ScopeState scope, ListState list,
    ChangesState changes, EngineStatus engine, String openFile)
{
    /** Rejects {@code null} except for the address and the open file. */
    public SessionState
    {
        Objects.requireNonNull(project);
        Objects.requireNonNull(binding);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(list);
        Objects.requireNonNull(changes);
        Objects.requireNonNull(engine);
    }

    /**
     * @return the SonarQube project with its server, or {@code null} when the project is not bound
     */
    public ServerProject serverProject()
    {
        return binding.kind() == BindingState.Kind.BOUND && serverUrl != null
            ? new ServerProject(serverUrl, binding.binding()) : null;
    }

    static SessionState initial(String project)
    {
        return new SessionState(project, null, BindingState.UNKNOWN, ScopeState.UNKNOWN, ListState.EMPTY,
            ChangesState.CALCULATING, EngineStatus.off(EngineStatus.OffReason.NOT_BOUND), null);
    }
}
