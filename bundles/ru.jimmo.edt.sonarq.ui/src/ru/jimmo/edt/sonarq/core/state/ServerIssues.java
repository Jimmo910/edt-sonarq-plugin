/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;

/**
 * The result of one server refresh.
 *
 * <p>Security hotspots are among the issues, but they are read by requests of their own that need a right of their
 * own, so their completeness is told apart.
 *
 * @param source names the analysed branch or the merge request; results of one source compete, a result of
 *     another source always replaces the current one. Not {@code null}
 * @param analysisId identifies the analysis the issues belong to, or {@code null} when it is not known; only good for
 *     comparing, also with the one of an analysed file
 * @param revision the analysed commit, or {@code null} when it is not known, as for any merge request
 * @param issues the unresolved issues and the hotspots, not {@code null}
 * @param completeness how much of the list of issues was read, without regard to the hotspots, not {@code null}
 * @param hotspots how much of the list of hotspots was read, or {@code null} when the server refused to give it
 * @param carriedOver the keys of the hotspots taken over from an earlier result because this one could not read them
 *     all, with the analysis that reported them last, empty when it is not known. Not {@code null}
 * @param serverTotal the number of issues and hotspots the server reported
 * @param loadedAt when the list was loaded, not {@code null}
 */
public record ServerIssues(String source, String analysisId, String revision, List<SonarIssue> issues,
    Completeness completeness, Completeness hotspots, Map<String, String> carriedOver, int serverTotal,
    Instant loadedAt)
{
    /** Copies the collections. */
    public ServerIssues
    {
        Objects.requireNonNull(source);
        Objects.requireNonNull(completeness);
        issues = List.copyOf(issues);
        carriedOver = Map.copyOf(carriedOver);
    }

    static boolean isHotspot(SonarIssue issue)
    {
        return issue.type() == SonarIssueType.SECURITY_HOTSPOT;
    }

    /**
     * Takes over the hotspots this result lacks, unless it has all of them.
     *
     * @param earlier the result before this one, not {@code null}
     * @return the result with the hotspots of the earlier one, or this one when there is nothing to take over or the
     *     earlier one is of another source, never {@code null}
     */
    public ServerIssues withHotspotsOf(ServerIssues earlier)
    {
        if (hotspots == Completeness.COMPLETE || !source.equals(earlier.source))
        {
            return this;
        }
        Set<String> keys = new HashSet<>();
        issues.forEach(issue -> keys.add(issue.key()));
        List<SonarIssue> all = new ArrayList<>(issues);
        Map<String, String> carried = new HashMap<>(carriedOver);
        String reportedBy = Objects.requireNonNullElse(earlier.analysisId, ""); //$NON-NLS-1$
        for (SonarIssue issue : earlier.issues)
        {
            if (isHotspot(issue) && keys.add(issue.key()))
            {
                all.add(issue);
                carried.put(issue.key(), earlier.carriedOver.getOrDefault(issue.key(), reportedBy));
            }
        }
        if (all.size() == issues.size())
        {
            return this;
        }
        return new ServerIssues(source, analysisId, revision, all, completeness,
            hotspots != null ? hotspots : Completeness.PARTIAL, carried, serverTotal, loadedAt);
    }
}
