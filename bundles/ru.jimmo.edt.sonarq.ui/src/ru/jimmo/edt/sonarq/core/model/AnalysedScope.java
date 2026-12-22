/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

import java.util.Objects;

/**
 * What the server analysed: a branch or a merge request of a project.
 *
 * @param projectKey the SonarQube project key, not {@code null}
 * @param branch the branch, or {@code null} for the main branch of a server without branches and for a merge
 *     request
 * @param mergeRequest the key of the merge request, or {@code null} for a branch
 */
public record AnalysedScope(String projectKey, String branch, String mergeRequest)
{
    /** Rejects a scope that names both a branch and a merge request. */
    public AnalysedScope
    {
        Objects.requireNonNull(projectKey);
        if (branch != null && mergeRequest != null)
        {
            throw new IllegalArgumentException("either a branch or a merge request"); //$NON-NLS-1$
        }
    }

    /**
     * @param projectKey the project key, not {@code null}
     * @param branch the branch, or {@code null} when the server has no branches
     * @return the scope, never {@code null}
     */
    public static AnalysedScope ofBranch(String projectKey, String branch)
    {
        return new AnalysedScope(projectKey, branch, null);
    }

    /**
     * @param projectKey the project key, not {@code null}
     * @param key the key of the merge request, not {@code null}
     * @return the scope, never {@code null}
     */
    public static AnalysedScope ofMergeRequest(String projectKey, String key)
    {
        return new AnalysedScope(projectKey, null, Objects.requireNonNull(key));
    }

    /**
     * @return whether this is a merge request
     */
    public boolean isMergeRequest()
    {
        return mergeRequest != null;
    }
}
