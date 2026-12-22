/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * Pairs reports of the same rule on the same line of the same text. Within a line, equal ranges and messages
 * win; two reports with known ranges that do not touch are never the same issue.
 */
final class IssuePairing
{
    /** The index of a report without a pair. */
    static final int NONE = -1;

    /** What to do with reports that agree on the rule and the line, but on neither the range nor the message. */
    enum Rest
    {
        /** They are different issues. */
        KEEP_APART,
        /** Pair them in order. */
        IN_ORDER,
        /** Pair them in order, but only when no report on the left would be left out. */
        IN_ORDER_IF_ALL_FIT
    }

    private IssuePairing()
    {
    }

    /**
     * Pairs two lists.
     *
     * @param left the first list; {@code null} elements stay without a pair
     * @param right the second list; {@code null} elements stay without a pair, earlier elements are preferred
     * @param rest the treatment of the uncertain rest, not {@code null}
     * @return for every element on the left the index of its pair on the right, or {@link #NONE}
     */
    static int[] pair(List<SonarIssue> left, List<SonarIssue> right, Rest rest)
    {
        int[] pairs = new int[left.size()];
        Arrays.fill(pairs, NONE);
        Map<Spot, List<Integer>> rightBySpot = bySpot(right);
        for (Map.Entry<Spot, List<Integer>> group : bySpot(left).entrySet())
        {
            List<Integer> open = group.getValue();
            List<Integer> free = rightBySpot.get(group.getKey());
            if (free == null)
            {
                continue;
            }
            match(left, right, open, free, pairs, (a, b) -> sameRange(a, b) && a.message().equals(b.message()));
            match(left, right, open, free, pairs, IssuePairing::sameRange);
            match(left, right, open, free, pairs, (a, b) -> a.message().equals(b.message()) && couldBeSame(a, b));
            if (rest == Rest.IN_ORDER || rest == Rest.IN_ORDER_IF_ALL_FIT && free.size() >= open.size())
            {
                match(left, right, open, free, pairs, IssuePairing::couldBeSame);
            }
        }
        return pairs;
    }

    private static void match(List<SonarIssue> left, List<SonarIssue> right, List<Integer> open,
        List<Integer> free, int[] pairs, BiPredicate<SonarIssue, SonarIssue> test)
    {
        open.removeIf(leftIndex ->
        {
            for (Integer rightIndex : free)
            {
                if (test.test(left.get(leftIndex), right.get(rightIndex)))
                {
                    pairs[leftIndex] = rightIndex;
                    free.remove(rightIndex);
                    return true;
                }
            }
            return false;
        });
    }

    private static boolean sameRange(SonarIssue a, SonarIssue b)
    {
        return a.range() != null && a.range().equals(b.range());
    }

    private static boolean couldBeSame(SonarIssue a, SonarIssue b)
    {
        return a.range() == null || b.range() == null || a.range().touches(b.range());
    }

    private static Map<Spot, List<Integer>> bySpot(List<SonarIssue> issues)
    {
        Map<Spot, List<Integer>> groups = new HashMap<>();
        for (int index = 0; index < issues.size(); index++)
        {
            SonarIssue issue = issues.get(index);
            if (issue != null)
            {
                groups.computeIfAbsent(new Spot(issue.ruleKey(), issue.line()), key -> new ArrayList<>())
                    .add(index);
            }
        }
        return groups;
    }

    /** A rule on a line. */
    private record Spot(String ruleKey, int line)
    {
    }
}
