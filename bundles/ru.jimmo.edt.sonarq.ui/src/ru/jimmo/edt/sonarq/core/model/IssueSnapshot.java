/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * A point-in-time snapshot of issues loaded for one {@link IssueQuery}.
 *
 * @param query the query this snapshot was loaded for, not {@code null}
 * @param issues the loaded issues, not {@code null}
 * @param serverTotal the total number of issues reported by the server
 * @param loadedAt the instant the snapshot was loaded, not {@code null}
 * @param leftOut how many issues are missing, only for the severities that lack some, or {@code null} when it is not
 *     known which ones are missing
 */
public record IssueSnapshot(IssueQuery query, List<SonarIssue> issues, int serverTotal, Instant loadedAt,
    Map<SonarSeverity, Integer> leftOut)
{
    /**
     * Creates a snapshot that does not know which issues are missing, if any.
     *
     * @param query the query this snapshot was loaded for, not {@code null}
     * @param issues the loaded issues, not {@code null}
     * @param serverTotal the total number of issues
     * @param loadedAt the instant the snapshot was loaded, not {@code null}
     */
    public IssueSnapshot(IssueQuery query, List<SonarIssue> issues, int serverTotal, Instant loadedAt)
    {
        this(query, issues, serverTotal, loadedAt, null);
    }

    /**
     * Tells whether there are more issues than were fetched.
     *
     * @return {@code true} when the snapshot is incomplete
     */
    public boolean truncated()
    {
        return serverTotal > issues.size();
    }
}
