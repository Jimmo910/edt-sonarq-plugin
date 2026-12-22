/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.List;
import java.util.Map;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * Server issues, including those that only an earlier list contained.
 *
 * @param all the issues, not {@code null}
 * @param unconfirmed the keys of the issues missing from the last list, which was incomplete and so does not prove
 *     that they are resolved, with the revision they were last reported at, empty when it is not known. Not
 *     {@code null}
 */
public record ListedIssues(List<SonarIssue> all, Map<String, String> unconfirmed)
{
    /** No issues. */
    public static final ListedIssues EMPTY = of(List.of());

    /** Copies the collections. */
    public ListedIssues
    {
        all = List.copyOf(all);
        unconfirmed = Map.copyOf(unconfirmed);
    }

    /**
     * @param issues the issues of the last list, not {@code null}
     * @return the issues, all confirmed, never {@code null}
     */
    public static ListedIssues of(List<SonarIssue> issues)
    {
        return new ListedIssues(issues, Map.of());
    }

    boolean isUnconfirmed(SonarIssue issue)
    {
        return unconfirmed.containsKey(issue.key());
    }

    /**
     * @param issue one of the issues, not {@code null}
     * @param revision the revision of the last list, may be {@code null}
     * @return whether the line of the issue is a line of that revision
     */
    boolean isReportedAt(SonarIssue issue, String revision)
    {
        String reported = unconfirmed.get(issue.key());
        return reported == null || reported.equals(revision);
    }
}
