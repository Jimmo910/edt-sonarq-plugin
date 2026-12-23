/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/**
 * Keeps the most severe issues of a report while it is being read, never more than the limit.
 *
 * <p>Minor and info issues count as equally severe, as in the view. Of the last severity that does not fit completely
 * the first issues of the report stay. A report lists its issues module by module, always in the same order of the
 * modules, so nearly every module has either all its issues of that severity or none, and the next check of a project
 * that hardly changed keeps the same ones.
 */
final class IssueSelection
{
    private final int limit;

    /** All issues ever kept, in the order of the report; {@code null} stands for one that had to give way. */
    private final List<SonarIssue> issues = new ArrayList<>();

    /** The indexes of the kept issues by rank, the most severe first. */
    private final List<Deque<Integer>> ranks =
        Stream.generate(() -> (Deque<Integer>)new ArrayDeque<Integer>()).limit(rank(SonarSeverity.INFO) + 1L).toList();

    private final Map<SonarSeverity, Integer> leftOut = new EnumMap<>(SonarSeverity.class);

    private int size;

    /**
     * @param limit the most issues to keep
     */
    IssueSelection(int limit)
    {
        this.limit = limit;
    }

    private static int rank(SonarSeverity severity)
    {
        return Math.min(severity.ordinal(), SonarSeverity.MINOR.ordinal());
    }

    /**
     * Tells whether the next issue is kept. When it is not, it is counted as left out.
     *
     * @param severity the severity of the issue, not {@code null}
     * @return whether to {@link #add} it
     */
    boolean accepts(SonarSeverity severity)
    {
        if (size < limit || rank(severity) < lowestRank())
        {
            return true;
        }
        leftOut.merge(severity, 1, Integer::sum);
        return false;
    }

    /** The rank of the least severe kept issues, {@code -1} when there are none. */
    private int lowestRank()
    {
        int rank = ranks.size() - 1;
        while (rank >= 0 && ranks.get(rank).isEmpty())
        {
            rank--;
        }
        return rank;
    }

    /**
     * Keeps an accepted issue. When there is no room, the last one of the least severe gives way.
     *
     * @param issue the issue, not {@code null}
     * @return the issue that gave way, or {@code null}
     */
    SonarIssue add(SonarIssue issue)
    {
        SonarIssue removed = null;
        if (size == limit)
        {
            removed = issues.set(ranks.get(lowestRank()).removeLast(), null);
            leftOut.merge(removed.severity(), 1, Integer::sum);
            size--;
        }
        ranks.get(rank(issue.severity())).addLast(issues.size());
        issues.add(issue);
        size++;
        return removed;
    }

    /**
     * @return the kept issues in the order of the report, never {@code null}
     */
    List<SonarIssue> issues()
    {
        return issues.stream().filter(Objects::nonNull).toList();
    }

    /**
     * @return how many issues were left out, only for the severities that lack some, never {@code null}
     */
    Map<SonarSeverity, Integer> leftOut()
    {
        return Map.copyOf(leftOut);
    }
}
