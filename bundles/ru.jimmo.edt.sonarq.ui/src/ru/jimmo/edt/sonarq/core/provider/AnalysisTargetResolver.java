/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.provider;

import java.util.List;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.ISonarServerClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;

/**
 * Asks the server where an analysis of a project would land.
 *
 * <p>Anything the server does not say plainly is a refusal, never a guess: the client reports 401, 403 and 404
 * as an empty edition and a missing project as an empty branch list, and taking either for "no branch support"
 * would upload a feature branch over the main one. Only the main branch name of a server without branches may
 * stay unknown: it is shown to the user and decides nothing.
 */
public final class AnalysisTargetResolver
{
    private static final String COMMUNITY = "community"; //$NON-NLS-1$

    /** The scanner expands property references in the values it is given, so such a name is not the target. */
    private static final String PROPERTY_REFERENCE = "${"; //$NON-NLS-1$

    private static final List<String> EDITIONS_WITH_BRANCHES =
        List.of("developer", "enterprise", "datacenter"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

    private AnalysisTargetResolver()
    {
    }

    /**
     * Establishes the analysis target. Performs network requests, so it must not run on the UI thread.
     *
     * @param client the server client, not {@code null}
     * @param projectKey the SonarQube project key, not {@code null}
     * @param localBranch the branch being analyzed, {@code null} or empty when unknown
     * @return the target, never {@code null}
     * @throws SonarServerException if a request fails
     * @throws AnalysisTargetException if the answers do not determine the target
     */
    public static AnalysisTarget resolve(ISonarServerClient client, String projectKey, String localBranch)
        throws SonarServerException, AnalysisTargetException
    {
        String local = localBranch != null && !localBranch.isEmpty() ? localBranch : null;
        checkName(projectKey);
        checkName(local);
        String edition = client.serverEdition();
        boolean community = COMMUNITY.equals(edition);
        if (community && !client.hasBranchPlugin(projectKey))
        {
            return new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, local,
                mainBranchOrNull(client, projectKey));
        }
        if (!community && (edition == null || !EDITIONS_WITH_BRANCHES.contains(edition)))
        {
            throw new AnalysisTargetException(AnalysisTargetException.Reason.EDITION_UNKNOWN);
        }
        List<BranchInfo> branches = client.listBranches(projectKey);
        Optional<String> main = mainBranchOf(branches);
        if (main.isEmpty())
        {
            throw new AnalysisTargetException(AnalysisTargetException.Reason.MAIN_BRANCH_UNKNOWN);
        }
        if (local == null || local.equals(main.get()))
        {
            checkName(main.get());
            return new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, main.get(), local, main.get());
        }
        boolean exists = branches.stream().anyMatch(branch -> local.equals(branch.name()));
        return new AnalysisTarget(
            exists ? AnalysisTarget.Kind.EXISTING_BRANCH : AnalysisTarget.Kind.NEW_BRANCH, local, local, main.get());
    }

    private static void checkName(String name) throws AnalysisTargetException
    {
        if (name != null && name.contains(PROPERTY_REFERENCE))
        {
            throw new AnalysisTargetException(AnalysisTargetException.Reason.EXPANDABLE_NAME);
        }
    }

    private static Optional<String> mainBranchOf(List<BranchInfo> branches)
    {
        return branches.stream().filter(BranchInfo::main).map(BranchInfo::name)
            .filter(name -> !name.isEmpty()).findFirst();
    }

    /** Older servers without branches may not answer this request, which must not prevent the analysis. */
    private static String mainBranchOrNull(ISonarServerClient client, String projectKey) throws SonarServerException
    {
        try
        {
            return mainBranchOf(client.listBranches(projectKey)).orElse(null);
        }
        catch (SonarServerException e)
        {
            if (e.getKind() == FailureKind.INTERRUPTED)
            {
                throw e;
            }
            return null;
        }
    }
}
