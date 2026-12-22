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

import ru.jimmo.edt.sonarq.core.client.FailureNote;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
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
     * Checks the pages of one query. A total that differs between them, or an issue that comes twice, means that the
     * list changed while it was read.
     *
     * @param pages all pages that were to be read, not {@code null}
     * @return whether they are pages of one unchanged list
     */
    static boolean agree(List<IssueSearchPage> pages)
    {
        int total = pages.get(0).total();
        Set<String> found = new HashSet<>();
        for (IssueSearchPage page : pages)
        {
            page.issues().forEach(issue -> found.add(issue.key()));
            found.addAll(page.closedKeys());
        }
        return pages.stream().allMatch(page -> page.total() == total)
            && found.size() == Math.min(total, IServerDataClient.MAX_RESULTS);
    }

    /**
     * Judges the list by the number of different issues: when pages shift while they are read, some issue comes
     * twice and another one is missing.
     *
     * @param total the number of issues the server reported
     * @param capped whether some issues are out of reach of any query
     * @param agreed whether the pages of every query agree
     * @param failure the failure that ended the reading, or {@code null}
     * @param singleRequest whether there was only one request
     * @return the list, never {@code null}
     */
    LoadedList finish(int total, boolean capped, boolean agreed, SonarServerException failure,
        boolean singleRequest)
    {
        Completeness completeness = Completeness.PARTIAL;
        boolean reliable = failure == null && agreed;
        if (reliable && keys.size() == total)
        {
            completeness = Completeness.COMPLETE;
        }
        else if (reliable && capped)
        {
            completeness = Completeness.TRUNCATED;
        }
        return new LoadedList(List.copyOf(issues), total - closed, completeness,
            failure != null ? failure.getKind() : null, FailureNote.of(failure), singleRequest);
    }
}
