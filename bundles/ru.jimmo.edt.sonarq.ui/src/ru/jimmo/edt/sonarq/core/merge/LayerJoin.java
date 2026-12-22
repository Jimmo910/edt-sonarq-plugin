/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/** Joins the issues of the analysed branch with those of the merge request. */
final class LayerJoin
{
    private LayerJoin()
    {
    }

    /**
     * Joins two layers. An issue of both keeps the identity it has in the branch and is marked as a part of the
     * merge request. Everything else stays: neither layer removes anything from the other one.
     *
     * @param baseline the issues of the branch, updated in place, not {@code null}
     * @param mergeRequest the issues of the merge request, not {@code null}
     * @return all issues without duplicates, never {@code null}
     */
    static List<ShownIssue> join(List<ShownIssue> baseline, List<ShownIssue> mergeRequest)
    {
        if (baseline.isEmpty() || mergeRequest.isEmpty())
        {
            List<ShownIssue> single = new ArrayList<>(baseline);
            single.addAll(mergeRequest);
            return single;
        }
        List<ShownIssue> rest = new ArrayList<>(mergeRequest);
        joinByKey(baseline, rest, issue -> issue.server().key());
        joinByKey(baseline, rest, issue -> issue.liveIndex() >= 0 ? issue.liveIndex() : null);
        joinByPlace(baseline, rest);
        List<ShownIssue> all = new ArrayList<>(baseline);
        all.addAll(rest);
        return all;
    }

    /**
     * Joins the fixed issues of two layers.
     *
     * @param baseline the merged branch layer, or {@code null}
     * @param mergeRequest the merged merge request layer, or {@code null}
     * @return the fixed issues without duplicates, never {@code null}
     */
    static List<SonarIssue> joinFixed(LayerMerge baseline, LayerMerge mergeRequest)
    {
        List<SonarIssue> fixed = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        if (baseline != null)
        {
            for (SonarIssue issue : baseline.fixed())
            {
                fixed.add(issue);
                seen.merge(code(issue, baseline), 1, Integer::sum);
            }
        }
        if (mergeRequest != null)
        {
            for (SonarIssue issue : mergeRequest.fixed())
            {
                if (seen.merge(code(issue, mergeRequest), -1, Integer::sum) < 0)
                {
                    fixed.add(issue);
                }
            }
        }
        return fixed;
    }

    /**
     * Joins the issues for which {@code keyOf} gives the same value.
     *
     * @param baseline the issues of the branch, not {@code null}
     * @param rest the merge request issues not joined yet; the joined ones are removed, not {@code null}
     * @param keyOf gives a value that is unique in each list, or {@code null}, not {@code null}
     */
    private static void joinByKey(List<ShownIssue> baseline, List<ShownIssue> rest,
        Function<ShownIssue, Object> keyOf)
    {
        Map<Object, ShownIssue> byKey = new HashMap<>();
        for (ShownIssue issue : baseline)
        {
            Object key = keyOf.apply(issue);
            if (key != null && !issue.inMergeRequest())
            {
                byKey.put(key, issue);
            }
        }
        rest.removeIf(issue ->
        {
            ShownIssue same = byKey.remove(keyOf.apply(issue));
            if (same != null)
            {
                same.join(issue);
            }
            return same != null;
        });
    }

    private static void joinByPlace(List<ShownIssue> baseline, List<ShownIssue> rest)
    {
        List<SonarIssue> left = baseline.stream()
            .map(issue -> issue.inMergeRequest() || issue.unknownPlace() ? null : issue.placement().issue()).toList();
        List<SonarIssue> right = rest.stream()
            .map(issue -> issue.unknownPlace() ? null : issue.placement().issue()).toList();
        int[] pairs = IssuePairing.pair(left, right, IssuePairing.Rest.KEEP_APART);
        List<ShownIssue> joined = new ArrayList<>();
        for (int index = 0; index < pairs.length; index++)
        {
            if (pairs[index] >= 0 && samePlace(baseline.get(index), rest.get(pairs[index])))
            {
                baseline.get(index).join(rest.get(pairs[index]));
                joined.add(rest.get(pairs[index]));
            }
        }
        rest.removeAll(joined);
    }

    private static boolean samePlace(ShownIssue one, ShownIssue other)
    {
        IssuePlace place = one.placement().place();
        if (place != other.placement().place())
        {
            return false;
        }
        if (place == IssuePlace.PROJECT || place == IssuePlace.OUTSIDE)
        {
            return one.server().componentKey().equals(other.server().componentKey());
        }
        // Reported lines are lines of two different texts, so the code has to agree as well.
        return place != IssuePlace.REPORTED || one.server().lineHash().equals(other.server().lineHash());
    }

    private static String code(SonarIssue issue, LayerMerge layer)
    {
        return issue.ruleKey() + '\n' + issue.message() + '\n' + layer.hashOf(issue);
    }
}
