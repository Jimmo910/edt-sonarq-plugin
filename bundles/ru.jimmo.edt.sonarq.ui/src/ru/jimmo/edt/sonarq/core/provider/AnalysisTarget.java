/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.provider;

/**
 * Where on the server the result of an analysis lands, as established from the server's own answers.
 *
 * @param kind what the upload does to the data already on the server, not {@code null}
 * @param branch the server branch to upload to, passed to the scanner as {@code sonar.branch.name};
 *     {@code null} only for {@link Kind#ONLY_ANALYSIS}, where the server accepts no branch name
 * @param localBranch the fixed or checked-out branch being analyzed, {@code null} when it is unknown (a
 *     detached HEAD, no git repository)
 */
public record AnalysisTarget(Kind kind, String branch, String localBranch)
{
    /** What an upload does to the data already on the server. */
    public enum Kind
    {
        /** Creates a branch the server does not know yet. */
        NEW_BRANCH,

        /** Overwrites a branch other than the main one. */
        EXISTING_BRANCH,

        /** Overwrites the main branch. */
        MAIN_BRANCH,

        /** The server has no branch support: replaces the only analysis of the project. */
        ONLY_ANALYSIS
    }

    /**
     * Tells whether the upload replaces something the server already has.
     *
     * @return {@code true} when the user has to confirm the run
     */
    public boolean needsConfirmation()
    {
        return kind != Kind.NEW_BRANCH;
    }

    /**
     * The branch a CI pipeline has to be started for.
     *
     * @return the target branch, the local one when the server has no branches, or {@code null} when unknown
     */
    public String ciBranch()
    {
        return branch != null ? branch : localBranch;
    }
}
