/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;
import ru.jimmo.edt.sonarq.core.state.LayerStatus;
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
 * @param changesProblem why {@code changes} are unknown, or known only for this session; not {@code null}
 * @param connection the state of the connection, not {@code null}
 * @param live the state of the live analysis, not {@code null}
 * @param progress the progress of the running refresh, or {@code null} when none is running
 * @param scopeNote what is unusual about the shown branch, one sentence for the user, or {@code null}
 * @param notice a message of the host above the list, or {@code null}
 * @param uncovered the project-relative paths of modules the list says nothing about, because they were changed while
 *     the whole project was being checked, not {@code null}
 * @param chosen the project-relative paths of the changed modules the live analysis takes care of, not {@code null}
 * @param skipped those of the other changed modules, deleted ones excluded, not {@code null}
 */
public record ViewInput(String project, List<ProjectOption> projects, ScopeOption scope, List<ScopeOption> scopes,
    ProjectIssuesSnapshot snapshot, String openFile, ChangeScope changes, ChangesProblem changesProblem,
    ConnectionStatus connection, LiveStatus live, RefreshProgress progress, String scopeNote,
    BannerModel notice, Set<String> uncovered, Set<String> chosen, Set<String> skipped)
{
    /** Copies the lists. */
    public ViewInput
    {
        projects = List.copyOf(projects);
        scopes = List.copyOf(scopes);
        uncovered = Set.copyOf(uncovered);
        chosen = Set.copyOf(chosen);
        skipped = Set.copyOf(skipped);
    }

    /**
     * @param project the name of the workspace project, or {@code null} when none is chosen
     * @return an input of a connected project nothing was loaded for, never {@code null}
     */
    public static ViewInput of(String project)
    {
        return new ViewInput(project, List.of(), null, List.of(), null, null, ChangeScope.unknown(),
            ChangesProblem.CALCULATING, ConnectionStatus.CONNECTED, LiveStatus.OFF, null, null, null, Set.of(),
            Set.of(), Set.of());
    }

    /**
     * @param newProjects the projects to switch to, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withProjects(List<ProjectOption> newProjects)
    {
        return new ViewInput(project, newProjects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, live, progress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param newScope the shown branch or merge request, or {@code null}
     * @param newScopes the ones to switch to, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withScope(ScopeOption newScope, List<ScopeOption> newScopes)
    {
        return new ViewInput(project, projects, newScope, newScopes, snapshot, openFile, changes, changesProblem,
            connection, live, progress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param newSnapshot the issues, or {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withSnapshot(ProjectIssuesSnapshot newSnapshot)
    {
        return new ViewInput(project, projects, scope, scopes, newSnapshot, openFile, changes, changesProblem,
            connection, live, progress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param path the project-relative path of the open module, or {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withOpenFile(String path)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, path, changes, changesProblem, connection,
            live, progress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param newChanges the files the user changed, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withChanges(ChangeScope newChanges)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, newChanges, ChangesProblem.NONE,
            connection, live, progress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param problem why the changes are not known, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withUnknownChanges(ChangesProblem problem)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, ChangeScope.unknown(), problem,
            connection, live, progress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param paths the modules changed in this session, not {@code null}
     * @param problem why the other changes are not known, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withEditedOnly(Set<String> paths, ChangesProblem problem)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, ChangeScope.of(paths), problem,
            connection, live, progress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param newConnection the state of the connection, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withConnection(ConnectionStatus newConnection)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            newConnection, live, progress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param newLive the state of the live analysis, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withLive(LiveStatus newLive)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, newLive, progress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param newProgress the progress of the running refresh, or {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withProgress(RefreshProgress newProgress)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, live, newProgress, scopeNote, notice, uncovered, chosen, skipped);
    }

    /**
     * @param note what is unusual about the shown branch, or {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withScopeNote(String note)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, live, progress, note, notice, uncovered, chosen, skipped);
    }

    /**
     * @param newNotice a message above the list, or {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withNotice(BannerModel newNotice)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, live, progress, scopeNote, newNotice, uncovered, chosen, skipped);
    }

    /**
     * @param paths the project-relative paths of the modules the list says nothing about, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withUncovered(Set<String> paths)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, live, progress, scopeNote, notice, paths, chosen, skipped);
    }

    /**
     * @param newChosen the changed modules the live analysis takes care of, not {@code null}
     * @param newSkipped the other changed modules, deleted ones excluded, not {@code null}
     * @return the changed copy, never {@code null}
     */
    public ViewInput withModules(Set<String> newChosen, Set<String> newSkipped)
    {
        return new ViewInput(project, projects, scope, scopes, snapshot, openFile, changes, changesProblem,
            connection, live, progress, scopeNote, notice, uncovered, newChosen, newSkipped);
    }

    /**
     * @param path the project-relative path of a module, not {@code null}
     * @return whether its present text was analysed live completely
     */
    boolean isCheckedLive(String path)
    {
        FileIssues file = issues().files().get(path);
        return file != null && file.liveState() == LiveState.COMPLETE && !file.stale();
    }

    /**
     * @return the modules neither the list nor the live analysis says anything about, never {@code null}
     */
    Set<String> unchecked()
    {
        return uncovered.stream().filter(path -> !isCheckedLive(path)).collect(Collectors.toSet());
    }

    /**
     * @return whether there is a full list of issues: that of the server, or without one that of the check of the whole
     *     project
     */
    boolean hasList()
    {
        return snapshot != null && (snapshot.baseline().isLoaded() || snapshot.mergeRequest().isLoaded());
    }

    /**
     * @return whether there is a full list or at least one issue of the live analysis
     */
    boolean hasContent()
    {
        return hasList() || !issues().withoutFile().isEmpty()
            || issues().files().values().stream().anyMatch(file -> !file.issues().isEmpty());
    }

    /**
     * @return whether only the changes of this session are known
     */
    boolean editedOnly()
    {
        return changes.known() && changesProblem != ChangesProblem.NONE;
    }

    /**
     * @param path the project-relative path of a module, not {@code null}
     * @return whether the user changed it, also when it is not known yet what else he changed
     */
    boolean isChanged(String path)
    {
        return changes.paths().contains(path) || chosen.contains(path) || skipped.contains(path);
    }

    /**
     * @return whether the user changed anything, also when it is not known yet what else he changed
     */
    boolean hasChanges()
    {
        return !changes.paths().isEmpty() || !chosen.isEmpty() || !skipped.isEmpty();
    }

    /**
     * Finds the changed modules the live analysis has said nothing about, so that they are not taken for clean.
     *
     * @return the states to show for them by project-relative path, never {@code null}
     */
    Map<String, LiveState> unread()
    {
        LiveState state = switch (live.kind())
        {
            case READY, PREPARING -> LiveState.PENDING;
            case FAILED, OFF -> LiveState.FAILED;
            // The user knows that nothing is analysed live.
            case DISABLED -> LiveState.NOT_ANALYSED;
        };
        Map<String, LiveState> unread = new HashMap<>();
        chosen.forEach(path -> unread.put(path, state));
        skipped.forEach(path -> unread.put(path, state == LiveState.PENDING ? LiveState.FAILED : state));
        unread.keySet().removeIf(path ->
        {
            FileIssues file = issues().files().get(path);
            return file != null && file.liveState() != LiveState.NOT_ANALYSED;
        });
        return unread;
    }

    /**
     * @return whether the check of the whole project found more issues than its list has
     */
    boolean isCheckCut()
    {
        return listSource() == ListSource.CHECK
            && Arrays.stream(SeverityGroup.values()).anyMatch(severity -> severity.isCutIn(issues().baseline()));
    }

    /**
     * @return whether the silence of the full list means that there are no issues: it has the list of the branch, or
     *     of the check of the whole project, not only that of a merge request; and it is not an empty one that a later
     *     failure or another checkout has made outdated
     */
    boolean provesClean()
    {
        LayerStatus branch = issues().baseline();
        return branch.isLoaded() && (branch.loaded() > 0 || !branch.stale());
    }

    /**
     * @return whether the list of a server is expected but proves nothing, so that nothing can be called clean
     */
    boolean lacksList()
    {
        return !provesClean() && !withoutServer();
    }

    /**
     * @return whether the user works without a server
     */
    boolean withoutServer()
    {
        return connection.kind() == ConnectionStatus.Kind.WITHOUT_SERVER;
    }

    /**
     * @return where the full list comes from, never {@code null}
     */
    ListSource listSource()
    {
        if (!hasList())
        {
            return withoutServer() ? ListSource.UNCHECKED : ListSource.NONE;
        }
        return withoutServer() ? ListSource.CHECK : ListSource.SERVER;
    }

    /**
     * @return the issues, never {@code null}
     */
    ProjectIssuesSnapshot issues()
    {
        return snapshot != null ? snapshot : ProjectIssuesSnapshot.EMPTY;
    }
}
