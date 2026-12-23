/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import ru.jimmo.edt.sonarq.core.merge.ListedIssues;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * One loaded layer of server issues, grouped by file.
 *
 * <p>An incomplete list does not prove that an issue it lacks is resolved. So it takes over the missing issues of the
 * list before it as unconfirmed ones; the next complete list drops them.
 *
 * @param issues the last accepted result, not {@code null}
 * @param byPath the issues of files of the workspace project by the path at the analysed revision, not
 *     {@code null}
 * @param withoutFile all other issues, not {@code null}
 * @param stale whether something newer is known to exist
 * @param outgrown whether a truncated result of the same source was refused: the project may have more issues now than
 *     the server gives out, and then no complete list will come
 */
record LayerData(ServerIssues issues, Map<String, ListedIssues> byPath, ListedIssues withoutFile, boolean stale,
    boolean outgrown)
{
    static LayerData of(ServerIssues issues, IssueMapping mapping)
    {
        return group(issues, issues.issues(), issues.carriedOver(), mapping);
    }

    private static LayerData group(ServerIssues last, List<SonarIssue> all, Map<String, String> unconfirmed,
        IssueMapping mapping)
    {
        Map<String, List<SonarIssue>> byPath = new HashMap<>();
        List<SonarIssue> withoutFile = new ArrayList<>();
        for (SonarIssue issue : all)
        {
            Optional<String> path = mapping.pathOf(issue);
            if (path.isPresent())
            {
                byPath.computeIfAbsent(path.get(), key -> new ArrayList<>()).add(issue);
            }
            else
            {
                withoutFile.add(issue);
            }
        }
        Map<String, ListedIssues> listed = new HashMap<>();
        byPath.forEach((path, issues) -> listed.put(path, listed(issues, unconfirmed)));
        return new LayerData(last, listed, listed(withoutFile, unconfirmed), false, false);
    }

    private static ListedIssues listed(List<SonarIssue> issues, Map<String, String> unconfirmed)
    {
        Map<String, String> own = new HashMap<>();
        for (SonarIssue issue : issues)
        {
            String analysisId = unconfirmed.get(issue.key());
            if (analysisId != null)
            {
                own.put(issue.key(), analysisId);
            }
        }
        return new ListedIssues(issues, own);
    }

    /**
     * @param covered tells by the path which files stay, not {@code null}
     * @param mapping the mapping this layer was built with, not {@code null}
     * @return this layer without the issues of other files; issues without a file stay, never {@code null}
     */
    LayerData only(Predicate<String> covered, IssueMapping mapping)
    {
        Map<String, ListedIssues> left = new HashMap<>(byPath);
        left.keySet().removeIf(covered.negate());
        List<SonarIssue> reported = issues.issues().stream()
            .filter(issue -> mapping.pathOf(issue).map(covered::test).orElse(true)).toList();
        return new LayerData(issues.reducedTo(reported, issues.analysisId()), left, withoutFile, stale, outgrown);
    }

    LayerData asStale()
    {
        return new LayerData(issues, byPath, withoutFile, true, outgrown);
    }

    /**
     * Applies a newer result.
     *
     * @param newer the newer result with the hotspots of this one, see {@link ServerIssues#withHotspotsOf}, not
     *     {@code null}
     * @param mapping the mapping this layer was built with, not {@code null}
     * @return a layer with the newer result, or this one marked as stale when it is of the same source and more
     *     complete, never {@code null}
     */
    LayerData followedBy(ServerIssues newer, IssueMapping mapping)
    {
        if (!issues.source().equals(newer.source()) || newer.completeness() == Completeness.COMPLETE)
        {
            return of(newer, mapping);
        }
        if (!yieldsTo(newer))
        {
            return new LayerData(issues, byPath, withoutFile, true,
                outgrown || newer.completeness() == Completeness.TRUNCATED);
        }
        Set<String> confirmed = new HashSet<>();
        newer.issues().forEach(issue -> confirmed.add(issue.key()));
        List<SonarIssue> all = new ArrayList<>(newer.issues());
        Map<String, String> unconfirmed = new HashMap<>(newer.carriedOver());
        String analysisId = Objects.requireNonNullElse(issues.analysisId(), ""); //$NON-NLS-1$
        Stream.concat(byPath.values().stream(), Stream.of(withoutFile)).forEach(listed ->
        {
            for (SonarIssue issue : listed.all())
            {
                if (!ServerIssues.isHotspot(issue) && !confirmed.contains(issue.key()))
                {
                    all.add(issue);
                    unconfirmed.put(issue.key(), listed.unconfirmed().getOrDefault(issue.key(), analysisId));
                }
            }
        });
        return group(newer, all, unconfirmed, mapping);
    }

    /** Tells whether an incomplete result of the same source may take the place of this one. */
    private boolean yieldsTo(ServerIssues newer)
    {
        boolean newAnalysis = newer.analysisId() == null || !newer.analysisId().equals(issues.analysisId());
        return newer.completeness().compareTo(issues.completeness()) <= 0
            || outgrown && newAnalysis && newer.completeness() == Completeness.TRUNCATED;
    }

    ListedIssues at(String path)
    {
        return byPath.getOrDefault(path, ListedIssues.EMPTY);
    }

    /**
     * Tells whether an issue of the analysed text that this list lacks is no news: the analysis did not find it, or
     * the user was told that it is left out.
     *
     * <p>That includes a list our own limit cut, for all severities. Those that fit are complete. Of the others it
     * lacks some, but these are counted as left out; if opening an unchanged module brought them back, the numbers
     * would grow with every module the user looks at. What appears in changed code is new either way. A list the
     * server cut lacks nobody knows what, so there the issue is shown.
     *
     * @return {@code true} if such an issue is not to be shown
     */
    boolean accountsForAll()
    {
        return issues.completeness() == Completeness.COMPLETE
            || issues.completeness() == Completeness.TRUNCATED && issues.leftOut() != null;
    }

    LayerStatus status()
    {
        return new LayerStatus(issues.source(), issues.analysisId(), issues.revision(), issues.completeness(),
            issues.hotspots(), stale, issues.issues().size() - issues.carriedOver().size(), issues.serverTotal(),
            issues.loadedAt(), issues.leftOut());
    }

    /**
     * Finds the files whose issues differ between two states of a layer.
     *
     * @param one a state, {@code null} when nothing is loaded
     * @param other another state, {@code null} when nothing is loaded
     * @return the paths, never {@code null}
     */
    static Set<String> differingPaths(LayerData one, LayerData other)
    {
        Map<String, ListedIssues> left = one != null ? one.byPath : Map.of();
        Map<String, ListedIssues> right = other != null ? other.byPath : Map.of();
        Set<String> paths = new HashSet<>(left.keySet());
        paths.addAll(right.keySet());
        paths.removeIf(path -> Objects.equals(left.get(path), right.get(path)));
        return paths;
    }
}
