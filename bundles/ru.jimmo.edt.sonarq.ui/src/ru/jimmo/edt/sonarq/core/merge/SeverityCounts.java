/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.Collection;

import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/**
 * Issue counts by severity.
 *
 * @param blocker the number of blocker issues
 * @param critical the number of critical issues
 * @param major the number of major issues
 * @param minor the number of minor issues
 * @param info the number of info issues
 */
public record SeverityCounts(int blocker, int critical, int major, int minor, int info)
{
    /** No issues. */
    public static final SeverityCounts ZERO = new SeverityCounts(0, 0, 0, 0, 0);

    /**
     * Counts issues.
     *
     * @param issues the issues, not {@code null}
     * @return the counts, never {@code null}
     */
    public static SeverityCounts of(Collection<MergedIssue> issues)
    {
        int[] counts = new int[SonarSeverity.values().length];
        for (MergedIssue merged : issues)
        {
            counts[merged.issue().severity().ordinal()]++;
        }
        return new SeverityCounts(counts[SonarSeverity.BLOCKER.ordinal()],
            counts[SonarSeverity.CRITICAL.ordinal()], counts[SonarSeverity.MAJOR.ordinal()],
            counts[SonarSeverity.MINOR.ordinal()], counts[SonarSeverity.INFO.ordinal()]);
    }

    /**
     * @param other the counts to add, not {@code null}
     * @return the sum, never {@code null}
     */
    public SeverityCounts plus(SeverityCounts other)
    {
        return new SeverityCounts(blocker + other.blocker, critical + other.critical, major + other.major,
            minor + other.minor, info + other.info);
    }

    /**
     * @return the number of issues of all severities
     */
    public int total()
    {
        return blocker + critical + major + minor + info;
    }
}
