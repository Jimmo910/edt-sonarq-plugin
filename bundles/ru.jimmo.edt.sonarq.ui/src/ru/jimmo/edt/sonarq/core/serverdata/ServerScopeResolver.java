/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScope.Reason;

/** Decides which branch and which merge request of the server belong to the working copy. */
public final class ServerScopeResolver
{
    private final ServerCapabilities server;

    private final ScopeRequest request;

    private final String mainBranch;

    private boolean choiceDropped;

    private ServerScopeResolver(ServerCapabilities server, ScopeRequest request)
    {
        this.server = server;
        this.request = request;
        this.mainBranch = server.branches().stream().filter(BranchInfo::main).map(BranchInfo::name).findFirst()
            .orElse(""); //$NON-NLS-1$
    }

    /**
     * Resolves the scope.
     *
     * @param server what the server has, not {@code null}
     * @param request what to resolve, not {@code null}
     * @return the outcome, never {@code null}
     */
    public static ScopeResolution resolve(ServerCapabilities server, ScopeRequest request)
    {
        return new ServerScopeResolver(server, request).resolve();
    }

    private ScopeResolution resolve()
    {
        if (server.problem() != null)
        {
            return new ScopeResolution.Unknown(server.problem(), server.failure());
        }
        if (!server.branchesSupported())
        {
            choiceDropped = request.choice() != null;
            return new ScopeResolution.Resolved(scope(mainBranch, null, Reason.NO_BRANCH_SUPPORT));
        }
        if (mainBranch.isEmpty())
        {
            return new ScopeResolution.Unknown(UnknownScopeReason.MAIN_BRANCH_UNKNOWN, null);
        }
        Optional<ServerScope> chosen = chosen();
        if (chosen.isPresent())
        {
            return new ScopeResolution.Resolved(chosen.get());
        }
        choiceDropped = request.choice() != null;
        return automatic();
    }

    private Optional<ServerScope> chosen()
    {
        ScopeChoice choice = request.choice();
        if (choice == null)
        {
            return Optional.empty();
        }
        if (choice.kind() == ScopeChoice.Kind.BRANCH)
        {
            return isAnalysed(choice.value())
                ? Optional.of(scope(choice.value(), null, Reason.BRANCH_CHOSEN)) : Optional.empty();
        }
        return server.mergeRequests().stream().filter(candidate -> candidate.key().equals(choice.value()))
            .findFirst().map(this::withMergeRequest);
    }

    private ScopeResolution automatic()
    {
        String branch = request.branch();
        if (branch == null)
        {
            return new ScopeResolution.Resolved(scope(mainBranch, null, Reason.NO_LOCAL_BRANCH));
        }
        List<MergeRequestInfo> candidates =
            server.mergeRequests().stream().filter(candidate -> candidate.branch().equals(branch)).toList();
        if (candidates.size() == 1)
        {
            return new ScopeResolution.Resolved(withMergeRequest(candidates.get(0)));
        }
        ServerScope withoutMergeRequest = isAnalysed(branch) ? scope(branch, null, Reason.BRANCH_ANALYSED)
            : scope(mainBranch, null, Reason.BRANCH_NOT_ANALYSED);
        return candidates.isEmpty() ? new ScopeResolution.Resolved(withoutMergeRequest)
            : new ScopeResolution.ChoiceNeeded(withoutMergeRequest, candidates);
    }

    private ServerScope withMergeRequest(MergeRequestInfo mergeRequest)
    {
        if (isAnalysed(mergeRequest.branch()))
        {
            return scope(mergeRequest.branch(), mergeRequest, Reason.BRANCH_ANALYSED);
        }
        // The user's changes are compared with the target, so its issues fit best.
        return Stream.of(mergeRequest.target(), mergeRequest.base()).filter(this::isAnalysed).findFirst()
            .map(branch -> scope(branch, mergeRequest, Reason.MERGE_REQUEST_TARGET))
            .orElseGet(() -> scope(mainBranch, mergeRequest, Reason.BRANCH_NOT_ANALYSED));
    }

    private ServerScope scope(String branch, MergeRequestInfo mergeRequest, Reason reason)
    {
        // The target is the branch in git; the base is the one the server compared with instead.
        String baseBranch = mergeRequest == null ? mainBranch
            : Stream.of(mergeRequest.target(), mergeRequest.base()).filter(name -> !name.isEmpty()).findFirst()
                .orElse(mainBranch);
        return new ServerScope(request.projectKey(), branch, server.branchesSupported(), mergeRequest, reason,
            baseBranch, choiceDropped);
    }

    private boolean isAnalysed(String branch)
    {
        return server.branches().stream().anyMatch(known -> known.name().equals(branch));
    }
}
