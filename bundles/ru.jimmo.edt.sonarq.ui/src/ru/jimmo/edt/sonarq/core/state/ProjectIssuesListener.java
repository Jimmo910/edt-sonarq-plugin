/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.util.Set;

/** Gets every published snapshot of a project, in order and outside the locks of {@link ProjectIssues}. */
@FunctionalInterface
public interface ProjectIssuesListener
{
    /**
     * Called on the thread of the publishing executor.
     *
     * @param snapshot the new snapshot, not {@code null}
     * @param changedPaths the files whose issues or text differ from the previous snapshot, removed files
     *     included, not {@code null}
     */
    void issuesChanged(ProjectIssuesSnapshot snapshot, Set<String> changedPaths);
}
