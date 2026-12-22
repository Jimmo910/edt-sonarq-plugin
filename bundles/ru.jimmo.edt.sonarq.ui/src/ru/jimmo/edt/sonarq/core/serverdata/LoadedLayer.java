/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;

/**
 * The issues of one branch or merge request, or why they could not be loaded.
 *
 * @param scope what was loaded, not {@code null}
 * @param issues the issues for {@code ProjectIssues.acceptRefresh}, or {@code null} when nothing was loaded
 * @param analysis the analysis they belong to, {@link AnalysisStamp#UNKNOWN} when it is not known, not
 *     {@code null}
 * @param hotspots whether the security hotspots are among the issues, or {@code null} when nothing was loaded
 * @param failure why the issues are missing or partial, or {@code null} when no request failed; a refusal to list
 *     the hotspots is not a failure
 */
public record LoadedLayer(AnalysedScope scope, ServerIssues issues, AnalysisStamp analysis, HotspotState hotspots,
    FailureKind failure)
{
    /** Requires the scope and the stamp. */
    public LoadedLayer
    {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(analysis);
    }

    static LoadedLayer failed(AnalysedScope scope, FailureKind failure)
    {
        return new LoadedLayer(scope, null, AnalysisStamp.UNKNOWN, null, failure);
    }

    /**
     * @return whether there are issues to show
     */
    public boolean isLoaded()
    {
        return issues != null;
    }
}
