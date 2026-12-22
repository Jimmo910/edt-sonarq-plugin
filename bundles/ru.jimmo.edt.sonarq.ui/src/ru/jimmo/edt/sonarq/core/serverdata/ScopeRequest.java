/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Objects;

/**
 * What the scope is resolved for.
 *
 * @param projectKey the SonarQube project key, not {@code null}
 * @param localBranch the checked-out branch, or {@code null} for a detached HEAD or a project outside git
 * @param branchOverride the branch from the settings that is used instead of the local one, or {@code null}
 * @param choice what the user chose, or {@code null}
 */
public record ScopeRequest(String projectKey, String localBranch, String branchOverride, ScopeChoice choice)
{
    /** Requires the project key. */
    public ScopeRequest
    {
        Objects.requireNonNull(projectKey);
    }

    /**
     * @return the branch to look for on the server, or {@code null} when it is not known
     */
    public String branch()
    {
        String name = branchOverride != null && !branchOverride.isEmpty() ? branchOverride : localBranch;
        return name != null && !name.isEmpty() ? name : null;
    }
}
