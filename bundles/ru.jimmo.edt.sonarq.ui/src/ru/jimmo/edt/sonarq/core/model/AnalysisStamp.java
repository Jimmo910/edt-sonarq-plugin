/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

import java.util.Objects;

/**
 * Tells which analysis of a branch or a merge request is the last one.
 *
 * @param key the key of the analysis, empty for a merge request and when the server tells only the date, not
 *     {@code null}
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

    /**
     * Compares by key; by date when one of the keys is not known.
     *
     * @param other another stamp of the same branch or merge request, not {@code null}
     * @return whether both are known and mean the same analysis
     */
    public boolean isSameAnalysis(AnalysisStamp other)
    {
        if (!key.isEmpty() && !other.key.isEmpty())
        {
            return key.equals(other.key);
        }
        return !date.isEmpty() && date.equals(other.date);
    }

    /**
     * Makes the identity by which issues and analysed texts are recognised as those of one analysis. It is only good
     * for comparing.
     *
     * @param scope the branch or the merge request the stamp was read for, not {@code null}
     * @return the identity, or {@code null} when the analysis is not known
     */
    public String identity(AnalysedScope scope)
    {
        if (!key.isEmpty())
        {
            return key;
        }
        if (date.isEmpty())
        {
            return null;
        }
        String name = scope.isMergeRequest() ? "request " + scope.mergeRequest() //$NON-NLS-1$
            : "branch " + Objects.requireNonNullElse(scope.branch(), ""); //$NON-NLS-1$ //$NON-NLS-2$
        return name + ' ' + date;
    }
}
