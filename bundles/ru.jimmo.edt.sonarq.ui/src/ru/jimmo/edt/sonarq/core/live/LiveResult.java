/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.util.List;
import java.util.Set;

/**
 * The outcome of the analysis of one text.
 *
 * @param modulePath the path of the module inside the mirror, with forward slashes
 * @param status how the analysis ended; only {@link Status#COMPLETE} proves that an issue is absent
 * @param diagnostics the findings; empty unless the status is {@link Status#COMPLETE} or
 *     {@link Status#PARSE_ERROR}
 * @param evaluatedRules the keys of the rules the engine was told to evaluate
 * @param engineVersion the version the server reported, empty when unknown
 * @param configurationFingerprint identifies the rules and parameters, see {@link LiveConfiguration}
 * @param failure the reason of {@link Status#ENGINE_FAILED}, otherwise {@code null}
 */
public record LiveResult(String modulePath, Status status, List<LiveDiagnostic> diagnostics,
    Set<String> evaluatedRules, String engineVersion, String configurationFingerprint, LiveFailure failure)
{
    /** How an analysis ended. */
    public enum Status
    {
        /** All rules were evaluated. */
        COMPLETE,

        /** The text has a syntax error: findings may be missing, so no issue may be removed because of them. */
        PARSE_ERROR,

        /** A newer request for the same module took the place of this one while it was waiting. */
        SUPERSEDED,

        /** The server answered with an error or an unusable report. */
        REJECTED,

        /** The engine failed before or during the analysis. */
        ENGINE_FAILED,

        /** The engine was stopped, or not started. */
        ENGINE_STOPPED
    }

    /** Makes the collections unmodifiable. */
    public LiveResult
    {
        diagnostics = List.copyOf(diagnostics);
        evaluatedRules = Set.copyOf(evaluatedRules);
    }

    /**
     * Tells whether the text was analysed, with or without a syntax error.
     *
     * @return {@code true} if {@link #diagnostics()} is meaningful
     */
    public boolean analysed()
    {
        return status == Status.COMPLETE || status == Status.PARSE_ERROR;
    }
}
