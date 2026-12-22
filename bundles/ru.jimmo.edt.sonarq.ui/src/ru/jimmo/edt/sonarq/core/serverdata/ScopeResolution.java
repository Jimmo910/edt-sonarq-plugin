/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.List;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;

/** The outcome of resolving the scope. */
public sealed interface ScopeResolution
{
    /**
     * The scope is clear.
     *
     * @param scope the scope, not {@code null}
     */
    record Resolved(ServerScope scope) implements ScopeResolution
    {
    }

    /**
     * Several merge requests come from the branch, and the user has to choose.
     *
     * @param withoutMergeRequest the scope to use until then, not {@code null}
     * @param candidates the merge requests, at least two, not {@code null}
     */
    record ChoiceNeeded(ServerScope withoutMergeRequest, List<MergeRequestInfo> candidates)
        implements ScopeResolution
    {
        /** Copies the list. */
        public ChoiceNeeded
        {
            candidates = List.copyOf(candidates);
        }
    }

    /**
     * The server did not tell enough. This says nothing about its branches and merge requests.
     *
     * @param reason what is not known, not {@code null}
     * @param failure the failed request, or {@code null} when no request failed
     */
    record Unknown(UnknownScopeReason reason, FailureKind failure) implements ScopeResolution
    {
    }
}
