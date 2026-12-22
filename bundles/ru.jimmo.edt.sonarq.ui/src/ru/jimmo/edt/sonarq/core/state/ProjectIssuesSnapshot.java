/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.util.Collections;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;

/**
 * An immutable state of all issues of one project. The scopes of the view are projections of it.
 *
 * @param version grows with every published snapshot
 * @param files the files by project-relative path: those with issues and those changed locally, not
 *     {@code null}
 * @param withoutFile the issues of the project itself and of files outside the workspace project, not
 *     {@code null}
 * @param baseline the state of the branch issues, not {@code null}
 * @param mergeRequest the state of the merge request issues, not {@code null}
 */
public record ProjectIssuesSnapshot(long version, SortedMap<String, FileIssues> files,
    List<MergedIssue> withoutFile, LayerStatus baseline, LayerStatus mergeRequest)
{
    /** The state before anything is loaded. */
    public static final ProjectIssuesSnapshot EMPTY = new ProjectIssuesSnapshot(0, new TreeMap<>(), List.of(),
        LayerStatus.NOT_LOADED, LayerStatus.NOT_LOADED);

    /** Copies the collections. */
    public ProjectIssuesSnapshot
    {
        files = Collections.unmodifiableSortedMap(new TreeMap<>(files));
        withoutFile = List.copyOf(withoutFile);
    }

    /**
     * Projects one file.
     *
     * @param path the project-relative path, not {@code null}
     * @param changes the files the user changed, needed to count the issues he fixed, not {@code null}
     * @return the issues of the file, never {@code null}
     */
    public IssueProjection file(String path, ChangeScope changes)
    {
        FileIssues file = files.get(path);
        return IssueProjection.of(file != null ? List.of(file) : List.of(), List.of(), changes);
    }

    /**
     * Projects the files the user changed.
     *
     * @param scope the changed files, not {@code null}
     * @return the issues of these files; for an unknown scope a projection that is not
     *     {@link IssueProjection#known() known}, never {@code null}
     */
    public IssueProjection changes(ChangeScope scope)
    {
        if (!scope.known())
        {
            return IssueProjection.unknown();
        }
        return IssueProjection.of(scope.paths().stream().sorted().map(files::get)
            .filter(file -> file != null).toList(), List.of(), scope);
    }

    /**
     * Projects the whole project.
     *
     * @param changes the files the user changed, needed to count the issues he fixed, not {@code null}
     * @return all issues, never {@code null}
     */
    public IssueProjection whole(ChangeScope changes)
    {
        return IssueProjection.of(files.values(), withoutFile, changes);
    }
}
