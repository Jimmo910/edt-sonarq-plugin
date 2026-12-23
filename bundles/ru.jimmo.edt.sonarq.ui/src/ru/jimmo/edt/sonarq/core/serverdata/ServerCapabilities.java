/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.FailureNote;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;

/**
 * The branches and merge requests a server has for a project, or why they are not known.
 *
 * @param branchesSupported whether the edition analyses branches and merge requests
 * @param branches the branches, not {@code null}
 * @param mergeRequests the merge requests, not {@code null}
 * @param problem what is not known, or {@code null} when everything is
 * @param failure the failure behind the problem, or {@code null} when no request failed
 * @param note what is known about that failure, not {@code null}
 */
public record ServerCapabilities(boolean branchesSupported, List<BranchInfo> branches,
    List<MergeRequestInfo> mergeRequests, UnknownScopeReason problem, FailureKind failure,
    FailureNote note)
{
    private static final Set<String> EDITIONS_WITH_BRANCHES =
        Set.of("developer", "enterprise", "datacenter"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

    private static final String COMMUNITY = "community"; //$NON-NLS-1$

    /** Copies the lists. */
    public ServerCapabilities
    {
        branches = List.copyOf(branches);
        mergeRequests = List.copyOf(mergeRequests);
        Objects.requireNonNull(note);
    }

    /**
     * Capabilities about whose failure, if there was one, nothing more is known.
     *
     * @param branchesSupported whether the edition analyses branches and merge requests
     * @param branches the branches, not {@code null}
     * @param mergeRequests the merge requests, not {@code null}
     * @param problem what is not known, or {@code null}
     * @param failure the failure behind the problem, or {@code null}
     */
    public ServerCapabilities(boolean branchesSupported, List<BranchInfo> branches,
        List<MergeRequestInfo> mergeRequests, UnknownScopeReason problem, FailureKind failure)
    {
        this(branchesSupported, branches, mergeRequests, problem, failure, FailureNote.NONE);
    }

    /**
     * Asks the server. A failed request is part of the result.
     *
     * @param client the client, not {@code null}
     * @param projectKey the project key, not {@code null}
     * @return the capabilities, never {@code null}
     * @throws SonarServerException only if the thread was interrupted
     */
    public static ServerCapabilities read(IServerDataClient client, String projectKey) throws SonarServerException
    {
        String edition;
        try
        {
            edition = client.edition();
        }
        catch (SonarServerException e)
        {
            return unknown(UnknownScopeReason.EDITION_UNKNOWN, e);
        }
        if (COMMUNITY.equals(edition))
        {
            return community(client, projectKey);
        }
        if (!EDITIONS_WITH_BRANCHES.contains(edition))
        {
            return new ServerCapabilities(false, List.of(), List.of(), UnknownScopeReason.EDITION_UNKNOWN, null);
        }
        List<BranchInfo> branches;
        try
        {
            branches = client.branches(projectKey);
        }
        catch (SonarServerException e)
        {
            return unknown(UnknownScopeReason.BRANCHES_UNAVAILABLE, e);
        }
        try
        {
            return new ServerCapabilities(true, branches, client.mergeRequests(projectKey), null, null);
        }
        catch (SonarServerException e)
        {
            return unknown(UnknownScopeReason.MERGE_REQUESTS_UNAVAILABLE, e);
        }
    }

    /** A plugin may give branches to this edition. Without it the server does not know the request at all. */
    private static ServerCapabilities community(IServerDataClient client, String projectKey)
        throws SonarServerException
    {
        List<MergeRequestInfo> mergeRequests;
        try
        {
            mergeRequests = client.mergeRequests(projectKey);
        }
        catch (SonarServerException e)
        {
            List<BranchInfo> branches =
                e.getKind() == FailureKind.NOT_FOUND ? mainBranchOnly(client, projectKey) : List.of();
            // Several branches come only from the plugin: then something else has refused the request.
            return e.getKind() == FailureKind.NOT_FOUND && branches.size() <= 1
                ? new ServerCapabilities(false, branches, List.of(), null, null)
                : unknown(UnknownScopeReason.MERGE_REQUESTS_UNAVAILABLE, e);
        }
        try
        {
            return new ServerCapabilities(true, client.branches(projectKey), mergeRequests, null, null);
        }
        catch (SonarServerException e)
        {
            return unknown(UnknownScopeReason.BRANCHES_UNAVAILABLE, e);
        }
    }

    /** The name of the only branch decides nothing without other branches, so it may stay unknown. */
    private static List<BranchInfo> mainBranchOnly(IServerDataClient client, String projectKey)
        throws SonarServerException
    {
        try
        {
            return client.branches(projectKey);
        }
        catch (SonarServerException e)
        {
            Interruption.rethrow(e);
            return List.of();
        }
    }

    private static ServerCapabilities unknown(UnknownScopeReason problem, SonarServerException failure)
        throws SonarServerException
    {
        Interruption.rethrow(failure);
        return new ServerCapabilities(false, List.of(), List.of(), problem, failure.getKind(),
            FailureNote.of(failure));
    }
}
