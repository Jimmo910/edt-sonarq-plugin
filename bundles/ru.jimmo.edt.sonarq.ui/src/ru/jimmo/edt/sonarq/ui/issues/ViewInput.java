/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.List;

import ru.jimmo.edt.sonarq.core.state.ChangeScope;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;

/**
 * Everything the view shows, collected by its host. Create it with {@link #of(String)}.
 *
 * @param project the name of the workspace project, or {@code null} when none is chosen
 * @param projects the projects to switch to, not {@code null}
 * @param scope the branch or the merge request whose issues are shown, or {@code null} when it is not known
 * @param scopes the branches and merge requests to switch to, not {@code null}
 * @param snapshot the issues, or {@code null} when nothing was loaded
 * @param openFile the project-relative path of the module in the active editor, or {@code null}
 * @param changes the files the user changed, not {@code null}
 * @param changesProblem why {@code changes} are unknown, not {@code null}
 * @param connection the state of the connection, not {@code null}
 * @param live the state of the live analysis, not {@code null}
 * @param progress the progress of the running refresh, or {@code null} when none is running
 */
public record ViewInput(String project, List<ProjectOption> projects, ScopeOption scope, List<ScopeOption> scopes,
    ProjectIssuesSnapshot snapshot, String openFile, ChangeScope changes, ChangesProblem changesProblem,
    ConnectionStatus connection, LiveStatus live, RefreshProgress progress)
{
    /** Copies the lists. */
    public ViewInput
    {
        projects = List.copyOf(projects);
        scopes = List.copyOf(scopes);
    }

    /**
     * @param project the name of the workspace project, or {@code null} when none is chosen
     * @return an input of a connected project nothing was loaded for, never {@code null}
     */
    public static ViewInput of(String project)
    {
        return new ViewInput(project, List.of(), null, List.of(), null, null, ChangeScope.unknown(),
            ChangesProblem.CALCULATING, ConnectionStatus.CONNECTED, LiveStatus.OFF, null);
    }

    /**
     * @param newProjects the projects to switch to, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withProjects(List<ProjectOption> newProjects)
    {
        return new ViewInput(project, newProjects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, live, progress);
    }

    /**
     * @param newScope the shown branch or merge request, or {@code null}
     * @param newScopes the ones to switch to, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withScope(ScopeOption newScope, List<ScopeOption> newScopes)
    {
        return new ViewInput(project, projects, newScope, newScopes, snapshot, openFile, changes, changesProblem,
            connection, live, progress);
    }

    /**
     * @param newSnapshot the issues, or {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withSnapshot(ProjectIssuesSnapshot newSnapshot)
    {
        return new ViewInput(project, projects, scope, scopes, newSnapshot, openFile, changes, changesProblem,
            connection, live, progress);
    }

    /**
     * @param path the project-relative path of the open module, or {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withOpenFile(String path)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, path, changes, changesProblem, connection,
            live, progress);
    }

    /**
     * @param newChanges the files the user changed, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withChanges(ChangeScope newChanges)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, newChanges, ChangesProblem.NONE,
            connection, live, progress);
    }

    /**
     * @param problem why the changes are not known, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withUnknownChanges(ChangesProblem problem)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, ChangeScope.unknown(), problem,
            connection, live, progress);
    }

    /**
     * @param newConnection the state of the connection, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withConnection(ConnectionStatus newConnection)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            newConnection, live, progress);
    }

    /**
     * @param newLive the state of the live analysis, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withLive(LiveStatus newLive)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, newLive, progress);
    }

    /**
     * @param newProgress the progress of the running refresh, or {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withProgress(RefreshProgress newProgress)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, live, newProgress);
    }

    /**
     * @return whether the server gave any list of issues
     */
    boolean hasServerData()
    {
        return snapshot != null && (snapshot.baseline().isLoaded() || snapshot.mergeRequest().isLoaded());
    }

    /**
     * @return whether there is a list of the server or at least one issue of the live analysis
     */
    boolean hasContent()
    {
        return hasServerData() || !issues().withoutFile().isEmpty()
            || issues().files().values().stream().anyMatch(file -> !file.issues().isEmpty());
    }

    /**
     * @return whether the list of a server is expected but was not loaded, so that nothing can be called clean
     */
    boolean lacksServerData()
    {
        return !hasServerData() && !withoutServer();
    }

    /**
     * @return whether the user works without a server
     */
    boolean withoutServer()
    {
        return connection.kind() == ConnectionStatus.Kind.WITHOUT_SERVER;
    }

    /**
     * @return the issues, never {@code null}
     */
    ProjectIssuesSnapshot issues()
    {
        return snapshot != null ? snapshot : ProjectIssuesSnapshot.EMPTY;
    }
}
