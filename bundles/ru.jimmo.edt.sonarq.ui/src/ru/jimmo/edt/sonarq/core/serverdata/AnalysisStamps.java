/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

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
