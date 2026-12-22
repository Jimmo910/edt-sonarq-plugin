/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.List;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeChoice;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeResolution;
import ru.jimmo.edt.sonarq.core.serverdata.ServerCapabilities;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScope;
import ru.jimmo.edt.sonarq.core.serverdata.UnknownScopeReason;

/**
 * Which branch and merge request the shown issues are taken from, and what else there is. While another branch is being
 * loaded, this is still the one before.
 *
 * @param scope the scope in use, or {@code null} when none is known yet
 * @param branches the branches of the server, empty when they are not known, not {@code null}
 * @param mergeRequests its merge requests, empty when they are not known, not {@code null}
 * @param candidates the merge requests of the local branch when there are several and the user has not chosen one,
 *     otherwise empty, not {@code null}
 * @param choice what the user chose, or {@code null}. Forgotten when another branch is checked out
 * @param problem why the server did not tell the scope last time, or {@code null}; {@code scope} is then an earlier one
 * @param failure the failed request behind the problem, or {@code null}
 */
public record ScopeState(ServerScope scope, List<BranchInfo> branches, List<MergeRequestInfo> mergeRequests,
    List<MergeRequestInfo> candidates, ScopeChoice choice, UnknownScopeReason problem, FailureKind failure)
{
    static final ScopeState UNKNOWN = new ScopeState(null, List.of(), List.of(), List.of(), null, null, null);

    /** Copies the lists. */
    public ScopeState
    {
        branches = List.copyOf(branches);
        mergeRequests = List.copyOf(mergeRequests);
        candidates = List.copyOf(candidates);
    }

    /** The scope remembered for this branch, until the server tells the current one. */
    ScopeState withCached(ServerScope cached)
    {
        return new ScopeState(cached, branches, mergeRequests, List.of(), choice, null, null);
    }

    ScopeState withChoice(ScopeChoice newChoice)
    {
        return new ScopeState(scope, branches, mergeRequests, candidates, newChoice, problem, failure);
    }

    /** The server told the scope, although it is not the one in use yet. */
    ScopeState withoutProblem()
    {
        return new ScopeState(scope, branches, mergeRequests, candidates, choice, null, null);
    }

    /** The merge request belongs to a branch that is not checked out any more. */
    ScopeState withoutMergeRequest()
    {
        return scope == null || scope.mergeRequest() == null ? this
            : new ScopeState(new ServerScope(scope.projectKey(), scope.branch(), scope.branchesSupported(), null,
                scope.reason(), scope.baseBranch(), scope.choiceDropped()), branches, mergeRequests, candidates,
                choice, problem, failure);
    }

    /** Tells whether the lists of another scope are the same ones. */
    boolean hasListsOf(ServerScope other)
    {
        return scope != null && scope.baseline().equals(other.baseline())
            && scope.mergeRequestScope().equals(other.mergeRequestScope());
    }

    /** Takes the answer of the server. An unknown scope leaves the one in use. */
    ScopeState with(ServerCapabilities server, ScopeResolution resolution)
    {
        return switch (resolution)
        {
            case ScopeResolution.Resolved resolved -> new ScopeState(resolved.scope(), server.branches(),
                server.mergeRequests(), List.of(), choice, null, null);
            case ScopeResolution.ChoiceNeeded needed -> new ScopeState(needed.withoutMergeRequest(),
                server.branches(), server.mergeRequests(), needed.candidates(), choice, null, null);
            case ScopeResolution.Unknown unknown -> new ScopeState(scope, branches, mergeRequests, candidates,
                choice, unknown.reason(), unknown.failure());
        };
    }
}
