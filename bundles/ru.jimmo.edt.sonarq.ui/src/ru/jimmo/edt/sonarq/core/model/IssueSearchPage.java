/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One page of an issue or security hotspot search.
 *
 * @param issues the open issues of the page, not {@code null}
 * @param closedKeys the keys of issues on the page that are not open any more, not {@code null}
 * @param total the number of issues on all pages
 * @param facet the number of issues by value of the requested facet, sorted by value, not {@code null}
 */
public record IssueSearchPage(List<SonarIssue> issues, List<String> closedKeys, int total,
    Map<String, Integer> facet)
{
    /** Copies the collections. */
    public IssueSearchPage
    {
        issues = List.copyOf(issues);
        closedKeys = List.copyOf(closedKeys);
        facet = Collections.unmodifiableMap(new TreeMap<>(facet));
    }

    /**
     * @return the number of issues the server sent, closed ones included
     */
    public int received()
    {
        return issues.size() + closedKeys.size();
    }
}
