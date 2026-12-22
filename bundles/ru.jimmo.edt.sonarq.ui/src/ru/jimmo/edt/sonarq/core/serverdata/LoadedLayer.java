/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.FailureNote;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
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
 * @param hotspotFailure why the security hotspots are missing or partial, or {@code null} when no request for them
 *     failed. The issues do not depend on it
 * @param failure why the issues are missing or partial, or {@code null} when no request failed
 * @param note what is known about that failure, not {@code null}
 * @param order grows with every load started, 0 for a layer that was not loaded now
 */
public record LoadedLayer(AnalysedScope scope, ServerIssues issues, AnalysisStamp analysis,
    FailureKind hotspotFailure, FailureKind failure, FailureNote note, long order)
{
    /** Requires the scope, the stamp and the note. */
    public LoadedLayer
    {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(analysis);
        Objects.requireNonNull(note);
    }

    static LoadedLayer failed(AnalysedScope scope, SonarServerException failure)
    {
        return new LoadedLayer(scope, null, AnalysisStamp.UNKNOWN, null, failure.getKind(),
            FailureNote.of(failure), 0);
    }

    /** Takes over the hotspots this layer lacks. */
    LoadedLayer withHotspotsOf(LoadedLayer earlier)
    {
        return new LoadedLayer(scope, issues.withHotspotsOf(earlier.issues), analysis, hotspotFailure, failure,
            note, order);
    }

    /**
     * @return whether there are issues to show
     */
    public boolean isLoaded()
    {
        return issues != null;
    }
}
