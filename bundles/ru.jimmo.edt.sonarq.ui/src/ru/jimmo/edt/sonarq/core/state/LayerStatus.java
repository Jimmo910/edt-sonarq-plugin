/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.time.Instant;
import java.util.Map;

import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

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
 * @param leftOut how many issues a limit left out because others are more severe, only for the severities that lack
 *     some; {@code null} when it is not known which ones an incomplete list lacks
 */
public record LayerStatus(String source, String analysisId, String revision, Completeness completeness,
    Completeness hotspots, boolean stale, int loaded, int serverTotal, Instant loadedAt,
    Map<SonarSeverity, Integer> leftOut)
{
    /** The status of a layer nothing was loaded for. */
    public static final LayerStatus NOT_LOADED =
        new LayerStatus(null, null, null, null, null, false, 0, 0, null);

    /**
     * Creates a status that does not know which issues the list lacks, if any.
     *
     * @param source the analysed branch or the merge request, or {@code null}
     * @param analysisId identifies the analysis, or {@code null}
     * @param revision the analysed commit, or {@code null}
     * @param completeness how much of the list was read, or {@code null}
     * @param hotspots how much of the security hotspots was read, or {@code null}
     * @param stale whether something newer is known to exist
     * @param loaded the number of issues in the last accepted list
     * @param serverTotal the number of issues the server reported
     * @param loadedAt when the list was loaded, or {@code null}
     */
    public LayerStatus(String source, String analysisId, String revision, Completeness completeness,
        Completeness hotspots, boolean stale, int loaded, int serverTotal, Instant loadedAt)
    {
        this(source, analysisId, revision, completeness, hotspots, stale, loaded, serverTotal, loadedAt, null);
    }

    /**
     * Tells whether a limit left out issues of a severity, or may have done so.
     *
     * @param severity the severity, not {@code null}
     * @return {@code true} when the number of the listed issues of this severity is not that of the found ones
     */
    public boolean lacks(SonarSeverity severity)
    {
        return leftOut != null ? leftOut.containsKey(severity) : completeness == Completeness.TRUNCATED;
    }

    /**
     * @return whether the layer has data
     */
    public boolean isLoaded()
    {
        return completeness != null;
    }
}
