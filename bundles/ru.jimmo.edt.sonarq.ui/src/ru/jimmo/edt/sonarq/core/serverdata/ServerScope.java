/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Objects;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;

/**
 * Which issues of the server belong to the working copy.
 *
 * @param projectKey the SonarQube project key, not {@code null}
 * @param branch the branch the full list of issues is taken from, empty when a server without branches does not
 *     name it, not {@code null}
 * @param branchesSupported whether requests may name a branch
 * @param mergeRequest the merge request that adds its issues, or {@code null}
 * @param reason why this branch was taken, not {@code null}
 * @param baseBranch the git branch the user's changes are compared with, empty when it is not known, not
 *     {@code null}
 * @param choiceDropped whether the choice of the user is not on the server any more and was not used
 */
public record ServerScope(String projectKey, String branch, boolean branchesSupported,
    MergeRequestInfo mergeRequest, Reason reason, String baseBranch, boolean choiceDropped)
{
    /** Why the branch was taken. */
    public enum Reason
    {
        /** The requested branch is analysed. */
        BRANCH_ANALYSED,
        /** The user chose the branch. */
        BRANCH_CHOSEN,
        /** Only the merge request is analysed: this is its target, or else the branch the server compared it with. */
        MERGE_REQUEST_TARGET,
        /** Neither the requested branch nor the target of its merge request is analysed: this is the main one. */
        BRANCH_NOT_ANALYSED,
        /** No branch is checked out, as with a detached HEAD: this is the main one. */
        NO_LOCAL_BRANCH,
        /** The server has only one branch. */
        NO_BRANCH_SUPPORT
    }

    /** Rejects {@code null} except for the merge request. */
    public ServerScope
    {
        Objects.requireNonNull(projectKey);
        Objects.requireNonNull(branch);
        Objects.requireNonNull(reason);
        Objects.requireNonNull(baseBranch);
    }

    /**
     * @return the scope of the full list of issues, never {@code null}
     */
    public AnalysedScope baseline()
    {
        return AnalysedScope.ofBranch(projectKey, branchesSupported ? branch : null);
    }

    /**
     * @return the scope of the merge request, empty when there is none
     */
    public Optional<AnalysedScope> mergeRequestScope()
    {
        return Optional.ofNullable(mergeRequest)
            .map(request -> AnalysedScope.ofMergeRequest(projectKey, request.key()));
    }
}
