/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.List;

import org.eclipse.core.resources.IProject;

import ru.jimmo.edt.sonarq.core.mapping.ComponentPathMapper;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.provider.BranchState;

/**
 * A loaded snapshot together with everything needed to interpret it. Kept as one object so that an issue can
 * never be resolved against another project's files or binding.
 *
 * @param project the project the issues were loaded for, not {@code null}
 * @param projectKey the key that maps component keys to files, not {@code null}
 * @param pathPrefix the prefix stripped from component paths, not {@code null}
 * @param local whether the issues came from a local analysis
 * @param snapshot the issues, not {@code null}
 * @param branchState the branch resolution of the load, not {@code null}
 */
record LoadedIssues(IProject project, String projectKey, String pathPrefix, boolean local,
    IssueSnapshot snapshot, BranchState branchState)
{
    /**
     * Returns the same load with an updated snapshot.
     *
     * @param newSnapshot the snapshot, not {@code null}
     * @return the copy, never {@code null}
     */
    LoadedIssues withSnapshot(IssueSnapshot newSnapshot)
    {
        return new LoadedIssues(project, projectKey, pathPrefix, local, newSnapshot, branchState);
    }

    /**
     * Maps the issues to files of {@link #project()}.
     *
     * @return the entries, never {@code null}
     */
    List<IssueEntry> entries()
    {
        return IssueTreeBuilder.toEntries(snapshot.issues(), projectKey, pathPrefix);
    }

    /**
     * Resolves the path of an issue inside {@link #project()}.
     *
     * @param issue the issue, not {@code null}
     * @return the project-relative path, or {@code null} when the component does not map into the project
     */
    String relativePathOf(SonarIssue issue)
    {
        return ComponentPathMapper.toProjectRelativePath(issue.componentKey(), projectKey, pathPrefix)
            .orElse(null);
    }
}
