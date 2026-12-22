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

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * One loaded layer of server issues, grouped by file.
 *
 * @param issues the loaded result, not {@code null}
 * @param byPath the issues of files of the workspace project by the path at the analysed revision, not
 *     {@code null}
 * @param withoutFile all other issues, not {@code null}
 * @param stale whether something newer is known to exist
 */
record LayerData(ServerIssues issues, Map<String, List<SonarIssue>> byPath, List<SonarIssue> withoutFile,
    boolean stale)
{
    static LayerData of(ServerIssues issues, IssueMapping mapping)
    {
        Map<String, List<SonarIssue>> byPath = new HashMap<>();
        List<SonarIssue> withoutFile = new ArrayList<>();
        for (SonarIssue issue : issues.issues())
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
        return new LayerData(issues, byPath, withoutFile, false);
    }

    LayerData asStale()
    {
        return new LayerData(issues, byPath, withoutFile, true);
    }

    /**
     * Tells whether a newer result may replace this one.
     *
     * @param newer the newer result, not {@code null}
     * @return {@code false} when it is of the same source and less complete
     */
    boolean yieldsTo(ServerIssues newer)
    {
        return !issues.source().equals(newer.source())
            || newer.completeness().compareTo(issues.completeness()) <= 0;
    }

    List<SonarIssue> at(String path)
    {
        return byPath.getOrDefault(path, List.of());
    }

    boolean isComplete()
    {
        return issues.completeness() == Completeness.COMPLETE;
    }

    LayerStatus status()
    {
        return new LayerStatus(issues.source(), issues.revision(), issues.completeness(), stale,
            issues.issues().size(), issues.serverTotal(), issues.loadedAt());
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
        Map<String, List<SonarIssue>> left = one != null ? one.byPath : Map.of();
        Map<String, List<SonarIssue>> right = other != null ? other.byPath : Map.of();
        Set<String> paths = new HashSet<>(left.keySet());
        paths.addAll(right.keySet());
        paths.removeIf(path -> Objects.equals(left.get(path), right.get(path)));
        return paths;
    }
}
