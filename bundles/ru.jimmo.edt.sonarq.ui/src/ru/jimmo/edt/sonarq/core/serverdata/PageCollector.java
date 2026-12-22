/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.model.IssueSearchPage;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.state.Completeness;

/** Joins pages into one list. An issue that is on several pages is taken once. */
final class PageCollector
{
    private final Set<String> keys = new HashSet<>();

    private final List<SonarIssue> issues = new ArrayList<>();

    private int closed;

    void add(IssueSearchPage page)
    {
        for (SonarIssue issue : page.issues())
        {
            if (keys.add(issue.key()))
            {
                issues.add(issue);
            }
        }
        for (String key : page.closedKeys())
        {
            closed += keys.add(key) ? 1 : 0;
        }
    }

    /**
     * Judges the list by the number of different issues: when pages shift while they are read, some issue comes
     * twice and another one is missing.
     *
     * @param total the number of issues the server reported
     * @param capped whether some issues are out of reach of any query
     * @param failure the failure that ended the reading, or {@code null}
     * @return the list, never {@code null}
     */
    LoadedList finish(int total, boolean capped, FailureKind failure)
    {
        Completeness completeness = Completeness.PARTIAL;
        if (failure == null && keys.size() == total)
        {
            completeness = Completeness.COMPLETE;
        }
        else if (failure == null && capped)
        {
            completeness = Completeness.TRUNCATED;
        }
        return new LoadedList(List.copyOf(issues), total - closed, completeness, failure);
    }
}
