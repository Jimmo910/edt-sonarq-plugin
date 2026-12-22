/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.provider;

import java.util.Objects;

/**
 * Where on the server the result of an analysis lands, as established from the server's own answers.
 *
 * @param kind what the upload does to the data already on the server, not {@code null}
 * @param branch the server branch to upload to, passed to the scanner as {@code sonar.branch.name};
 *     {@code null} for {@link Kind#ONLY_ANALYSIS}, where the server accepts no branch name, and for
 *     {@link Kind#PIPELINE_DECIDES}
 * @param localBranch the fixed or checked-out branch being analyzed, {@code null} when it is unknown (a
 *     detached HEAD, no git repository)
 * @param mainBranch the name of the server's main branch, {@code null} when the server did not tell it
 */
public record AnalysisTarget(Kind kind, String branch, String localBranch, String mainBranch)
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
        ONLY_ANALYSIS,

        /** A CI pipeline chooses the branch itself, so any of them may be overwritten, the main one included. */
        PIPELINE_DECIDES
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

    /**
     * The same project state for a pipeline that is not told which branch to analyze.
     *
     * @return the target of kind {@link Kind#PIPELINE_DECIDES}, never {@code null}
     */
    public AnalysisTarget decidedByPipeline()
    {
        return new AnalysisTarget(Kind.PIPELINE_DECIDES, null, localBranch, mainBranch);
    }

    /**
     * Tells whether an upload to the other target overwrites the same data as an upload to this one.
     *
     * @param other the target to compare with, not {@code null}
     * @return {@code true} when what the user agreed to for one of them holds for the other
     */
    public boolean sameUpload(AnalysisTarget other)
    {
        // With branches, the main one matters only as the target itself, and is then compared as such.
        return kind == other.kind && Objects.equals(branch, other.branch)
            && (kind != Kind.ONLY_ANALYSIS || Objects.equals(mainBranch, other.mainBranch));
    }
}
