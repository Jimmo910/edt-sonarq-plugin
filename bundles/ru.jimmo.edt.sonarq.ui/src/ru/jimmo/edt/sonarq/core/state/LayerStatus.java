/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.time.Instant;

/**
 * What a snapshot knows about one layer of server issues.
 *
 * @param source the analysed branch or the merge request, {@code null} when nothing is loaded
 * @param analysisId identifies the analysis, {@code null} when it is not known
 * @param revision the analysed commit, {@code null} when it is not known
 * @param completeness how much of the list was read, {@code null} when nothing is loaded. An incomplete list is
 *     shown together with the issues of earlier lists it lacks, which are marked as stale
 * @param hotspots how much of the security hotspots was read, {@code null} when the server does not give them out or
 *     nothing is loaded. Hotspots of earlier lists stay as stale ones when this is not {@link Completeness#COMPLETE}
 * @param stale whether a later refresh failed or was worse, or the checkout changed since
 * @param loaded the number of issues in the last accepted list
 * @param serverTotal the number of issues the server reported
 * @param loadedAt when the list was loaded, {@code null} when nothing is loaded
 */
public record LayerStatus(String source, String analysisId, String revision, Completeness completeness,
    Completeness hotspots, boolean stale, int loaded, int serverTotal, Instant loadedAt)
{
    /** The status of a layer nothing was loaded for. */
    public static final LayerStatus NOT_LOADED =
        new LayerStatus(null, null, null, null, null, false, 0, 0, null);

    /**
     * @return whether the layer has data
     */
    public boolean isLoaded()
    {
        return completeness != null;
    }
}
