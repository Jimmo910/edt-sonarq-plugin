/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;

/** Reads which analysis is the last one. */
final class AnalysisStamps
{
    private AnalysisStamps()
    {
    }

    /**
     * Asks for the last analysis and, when the server refuses to list the analyses of a branch, for the date in the
     * list of branches.
     *
     * @param client the client, not {@code null}
     * @param scope the branch or the merge request, not {@code null}
     * @return the stamp, {@link AnalysisStamp#UNKNOWN} when the server refuses to tell, never {@code null}
     * @throws SonarServerException if a call fails for another reason
     */
    static AnalysisStamp read(IServerDataClient client, AnalysedScope scope) throws SonarServerException
    {
        try
        {
            return client.lastAnalysis(scope);
        }
        catch (SonarServerException e)
        {
            rethrowUnlessRefused(e);
        }
        return scope.isMergeRequest() ? AnalysisStamp.UNKNOWN : readFromBranches(client, scope);
    }

    /**
     * @param stamp what {@link #read} gave for a branch, not {@code null}
     * @return whether the history of the analyses told it: it is neither unknown nor only the date from the list of
     *     branches, which also a user gets who may not read the project
     */
    static boolean isFromHistory(AnalysisStamp stamp)
    {
        return !stamp.key().isEmpty();
    }

    /**
     * Finds out whether a branch that seems to have no issues, and whose history of analyses told nothing, is really
     * clean: it is when the project may be read and the date of an analysis is known.
     *
     * @param client the client, not {@code null}
     * @param scope the branch, not {@code null}
     * @param stamp what {@link #read} gave for it, not {@code null}
     * @return {@code null} for a clean branch, otherwise the reason as a failure: {@link FailureKind#NOT_FOUND}, also
     *     for a project the user may not read, {@link FailureKind#BRANCH_NOT_FOUND},
     *     {@link FailureKind#NOT_ANALYSED} or {@link FailureKind#ANALYSES_REFUSED}
     * @throws SonarServerException if a call fails for another reason
     */
    static SonarServerException whyUnknown(IServerDataClient client, AnalysedScope scope, AnalysisStamp stamp)
        throws SonarServerException
    {
        String hidden = whyHidden(client, scope);
        if (hidden != null)
        {
            if (scope.branch() != null
                && whyHidden(client, AnalysedScope.ofBranch(scope.projectKey(), null)) == null)
            {
                return new SonarServerException(FailureKind.BRANCH_NOT_FOUND, hidden, null);
            }
            return new SonarServerException(404, hidden);
        }
        if (stamp.isKnown())
        {
            return null;
        }
        try
        {
            client.lastAnalysis(scope);
            return new SonarServerException(FailureKind.NOT_ANALYSED,
                "The server has no analysis of the project", null); //$NON-NLS-1$
        }
        catch (SonarServerException e)
        {
            rethrowUnlessRefused(e);
            return new SonarServerException(FailureKind.ANALYSES_REFUSED, e.getMessage(), e);
        }
    }

    /** Returns why the user does not get to see the scope, or {@code null} when he does. */
    private static String whyHidden(IServerDataClient client, AnalysedScope scope) throws SonarServerException
    {
        try
        {
            return client.exists(scope) ? null : "No such project or branch on the server"; //$NON-NLS-1$
        }
        catch (SonarServerException e)
        {
            if (e.getKind() == FailureKind.FORBIDDEN)
            {
                return e.getMessage();
            }
            throw e;
        }
    }

    private static AnalysisStamp readFromBranches(IServerDataClient client, AnalysedScope scope)
        throws SonarServerException
    {
        try
        {
            return client.branches(scope.projectKey()).stream().filter(branch -> isBranchOf(scope, branch)).findFirst()
                .map(branch -> new AnalysisStamp("", branch.analysisDate(), null)) //$NON-NLS-1$
                .orElse(AnalysisStamp.UNKNOWN);
        }
        catch (SonarServerException e)
        {
            rethrowUnlessRefused(e);
            return AnalysisStamp.UNKNOWN;
        }
    }

    private static boolean isBranchOf(AnalysedScope scope, BranchInfo branch)
    {
        return scope.branch() == null ? branch.main() : branch.name().equals(scope.branch());
    }

    private static void rethrowUnlessRefused(SonarServerException failure) throws SonarServerException
    {
        switch (failure.getKind())
        {
            case UNAUTHORIZED, FORBIDDEN, NOT_FOUND ->
            {
                // The caller has an answer for a refusal.
            }
            default -> throw failure;
        }
    }
}
