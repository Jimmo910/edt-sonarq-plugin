/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
     * Joins the issues of two layers that the current text does not have. Their places are compared in the analysed
     * text of the merge request, or, when a text is not known, as reported.
     *
     * @param baseline the branch layer, {@code null} when it is not loaded
     * @param baselineHidden its hidden issues, not {@code null}
     * @param mergeRequest the merge request layer, {@code null} when there is none
     * @param mergeRequestHidden its hidden issues, not {@code null}
     * @return the hidden issues without duplicates, never {@code null}
     */
    static List<SonarIssue> joinHidden(ServerLayer baseline, List<SonarIssue> baselineHidden,
        ServerLayer mergeRequest, List<SonarIssue> mergeRequestHidden)
    {
        if (baselineHidden.isEmpty() || mergeRequestHidden.isEmpty())
        {
            return baselineHidden.isEmpty() ? mergeRequestHidden : baselineHidden;
        }
        SourceText from = baseline.analysed().text();
        SourceText to = mergeRequest.analysed().text();
        Relocator between = from != null && to != null ? new Relocator(from, to) : null;
        List<ShownIssue> left = baselineHidden.stream().map(issue -> hidden(issue, null,
            between != null && baseline.isOnAnalysedText(issue) ? between.place(issue) : Placement.reported(issue)))
            .toList();
        List<ShownIssue> right = mergeRequestHidden.stream().map(issue -> hidden(issue, issue.key(),
            between != null && mergeRequest.isOnAnalysedText(issue) ? Placement.verified(issue)
                : Placement.reported(issue)))
            .toList();
        return join(left, right).stream().map(ShownIssue::server).toList();
    }

    private static ShownIssue hidden(SonarIssue issue, String mergeRequestKey, Placement placement)
    {
        return new ShownIssue(issue, null, placement, IssuePairing.NONE, mergeRequestKey, false, false);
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
        Map<Place, List<ShownIssue>> candidates = byPlace(rest);
        Set<ShownIssue> joined = new HashSet<>();
        byPlace(baseline.stream().filter(issue -> !issue.inMergeRequest()).toList()).forEach((place, left) ->
        {
            List<ShownIssue> right = candidates.getOrDefault(place, List.of());
            int[] pairs = IssuePairing.pair(placed(left), placed(right), IssuePairing.Rest.KEEP_APART);
            for (int index = 0; index < pairs.length; index++)
            {
                if (pairs[index] >= 0)
                {
                    left.get(index).join(right.get(pairs[index]));
                    joined.add(right.get(pairs[index]));
                }
            }
        });
        rest.removeIf(joined::contains);
    }

    /** Groups the issues whose lines can be compared; an issue without a place is in no group. */
    private static Map<Place, List<ShownIssue>> byPlace(List<ShownIssue> issues)
    {
        Map<Place, List<ShownIssue>> groups = new HashMap<>();
        for (ShownIssue issue : issues)
        {
            if (!issue.unknownPlace() && !issue.placement().isDeleted())
            {
                groups.computeIfAbsent(Place.of(issue), key -> new ArrayList<>()).add(issue);
            }
        }
        return groups;
    }

    private static List<SonarIssue> placed(List<ShownIssue> issues)
    {
        return issues.stream().map(issue -> issue.placement().issue()).toList();
    }

    /**
     * What two issues must have in common before their lines are compared.
     *
     * @param kind the kind of the place, not {@code null}
     * @param text identifies the text the lines belong to, not {@code null}
     */
    private record Place(IssuePlace kind, String text)
    {
        static Place of(ShownIssue issue)
        {
            IssuePlace kind = issue.placement().place();
            return new Place(kind, switch (kind)
            {
                case PROJECT, OUTSIDE -> issue.server().componentKey();
                // Reported lines are lines of two different texts, so the code has to agree as well.
                case REPORTED -> issue.server().lineHash();
                default -> ""; //$NON-NLS-1$
            });
        }
    }
}
