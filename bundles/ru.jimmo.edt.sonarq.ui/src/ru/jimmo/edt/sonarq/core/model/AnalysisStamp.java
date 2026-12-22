/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

import java.util.Objects;

/**
 * Identifies the last analysis of a branch or a merge request.
 *
 * @param key the key of the analysis, empty for a merge request, not {@code null}
 * @param date the date as the server wrote it, not {@code null}
 * @param revision the analysed commit, or {@code null} when it is not known, as for any merge request
 */
public record AnalysisStamp(String key, String date, String revision)
{
    /** The stamp when there was no analysis, or the server does not tell. */
    public static final AnalysisStamp UNKNOWN = new AnalysisStamp("", "", null); //$NON-NLS-1$ //$NON-NLS-2$

    /** Rejects {@code null} except for the revision. */
    public AnalysisStamp
    {
        Objects.requireNonNull(key);
        Objects.requireNonNull(date);
    }

    /**
     * @return whether the stamp identifies an analysis
     */
    public boolean isKnown()
    {
        return !key.isEmpty() || !date.isEmpty();
    }
}
