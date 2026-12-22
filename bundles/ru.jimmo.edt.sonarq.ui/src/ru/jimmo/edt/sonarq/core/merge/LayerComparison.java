/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * The difference between the live results of the text the server analysed (the old one) and of a local text (the
 * new one), applied to the server's issues.
 *
 * <p>Old and new diagnostics are the same issue when the diff maps one line to the other, or when the same line
 * of code was moved. A diagnostic on a rewritten line is taken for the old one only if the server knows the old
 * one and the message is the same; otherwise it is a new issue, so that nothing is hidden by a guess.
 */
final class LayerComparison
{
    /** The rule was not compared, or the engine does not report this server issue. */
    static final int NOT_COMPARED = -1;

    /** The engine reported the issue on the old text and does not report it on the new one. */
    static final int GONE = -2;

    private final Relocator oldToNew;

    private final LiveAnalysis newer;

    private final Set<String> rules;

    private final boolean stale;

    /** The old diagnostics of the compared rules. */
    private final List<SonarIssue> older;

    /** For every old diagnostic the index of the new one. */
    private final int[] newOfOld;

    /** For every server issue the index of the new diagnostic, {@link #GONE} or {@link #NOT_COMPARED}. */
    private final int[] newOfServer;

    /** Whether a new diagnostic is an unchanged old one. */
    private final boolean[] wasThere;

    private LayerComparison(ServerLayer layer, LiveAnalysis newer, Relocator oldToNew)
    {
        AnalysedFile analysed = layer.analysed();
        LiveAnalysis old = analysed.analysis();
        this.newer = newer;
        this.oldToNew = oldToNew;
        this.stale = analysed.liveState() == LiveState.STALE;
        this.rules = new HashSet<>(newer.evaluatedRules());
        if (old != null)
        {
            rules.retainAll(old.evaluatedRules());
        }
        this.older = old != null ? old.issues().stream().filter(issue -> covers(issue.ruleKey())).toList() : List.of();
        this.wasThere = new boolean[newer.issues().size()];
        this.newOfOld = pairOldWithNew();
        for (int index : newOfOld)
        {
            if (index >= 0)
            {
                wasThere[index] = true;
            }
        }
        this.newOfServer = followServerIssues(layer);
    }

    /**
     * Compares when both results are there.
     *
     * @param layer the server issues and the analysed text, not {@code null}
     * @param newer the live result of the local text, not {@code null}
     * @param oldToNew finds places of the analysed text in the text of {@code newer}, {@code null} when the
     *     analysed text is not known
     * @return the comparison, or {@code null} when there is nothing to compare with
     */
    static LayerComparison of(ServerLayer layer, LiveAnalysis newer, Relocator oldToNew)
    {
        AnalysedFile analysed = layer.analysed();
        if (analysed.presence() == AnalysedFile.Presence.ABSENT)
        {
            return new LayerComparison(layer, newer, null);
        }
        boolean comparable = oldToNew != null && analysed.analysis() != null
            && analysed.analysis().engine().equals(newer.engine());
        return comparable ? new LayerComparison(layer, newer, oldToNew) : null;
    }

    /**
     * Tells whether the analysed text is the one a server issue was reported on.
     *
     * @param issue the server issue, not {@code null}
     * @param text the analysed text, not {@code null}
     * @return {@code false} when the line does not exist or has another hash
     */
    static boolean agrees(SonarIssue issue, SourceText text)
    {
        return issue.line() <= 0 || text.has(issue.line())
            && (issue.lineHash().isEmpty() || issue.lineHash().equals(text.hash(issue.line())));
    }

    /**
     * @param ruleKey the rule key, not {@code null}
     * @return whether both results evaluated the rule
     */
    boolean covers(String ruleKey)
    {
        return rules.contains(ruleKey);
    }

    /**
     * @param liveIndex the index of a new diagnostic
     * @return whether the engine reported it on the old text too
     */
    boolean wasThere(int liveIndex)
    {
        return wasThere[liveIndex];
    }

    /**
     * @param serverIndex the index of a server issue
     * @return the index of its new diagnostic, {@link #GONE} or {@link #NOT_COMPARED}
     */
    int follow(int serverIndex)
    {
        return newOfServer[serverIndex];
    }

    /**
     * @return whether the old result is of an older engine or profile
     */
    boolean stale()
    {
        return stale;
    }

    private int[] pairOldWithNew()
    {
        List<SonarIssue> moved = new ArrayList<>(older.size());
        for (SonarIssue issue : older)
        {
            Placement placement = oldToNew.place(issue);
            moved.add(placement.known() ? placement.issue() : null);
        }
        List<SonarIssue> current = newer.issues().stream()
            .map(issue -> covers(issue.ruleKey()) ? issue : null).toList();
        int[] pairs = IssuePairing.pair(moved, current, IssuePairing.Rest.IN_ORDER);
        pairMovedCode(pairs);
        return pairs;
    }

    /** Pairs the rest by rule, message and code when such a diagnostic is the only one on both sides. */
    private void pairMovedCode(int[] pairs)
    {
        Map<String, Integer> oldByCode = new HashMap<>();
        for (int index = 0; index < pairs.length; index++)
        {
            if (pairs[index] < 0)
            {
                addUnique(oldByCode, older.get(index), oldToNew.from(), index);
            }
        }
        Set<Integer> taken = new HashSet<>();
        Arrays.stream(pairs).forEach(taken::add);
        Map<String, Integer> newByCode = new HashMap<>();
        for (int index = 0; index < newer.issues().size(); index++)
        {
            if (!taken.contains(index))
            {
                addUnique(newByCode, newer.issues().get(index), newer.text(), index);
            }
        }
        oldByCode.forEach((code, oldIndex) ->
        {
            int newIndex = newByCode.getOrDefault(code, IssuePairing.NONE);
            if (oldIndex >= 0 && newIndex >= 0)
            {
                pairs[oldIndex] = newIndex;
            }
        });
    }

    private static void addUnique(Map<String, Integer> byCode, SonarIssue issue, SourceText text, int index)
    {
        if (text.has(issue.line()) && !text.line(issue.line()).isBlank())
        {
            String code = issue.ruleKey() + '\n' + issue.message() + '\n' + text.compact(issue.line());
            byCode.merge(code, index, (one, other) -> IssuePairing.NONE);
        }
    }

    private int[] followServerIssues(ServerLayer layer)
    {
        int[] follow = new int[layer.issues().size()];
        Arrays.fill(follow, NOT_COMPARED);
        if (older.isEmpty())
        {
            return follow;
        }
        List<SonarIssue> server = layer.issues().stream()
            .map(issue -> agrees(issue, oldToNew.from()) ? issue : null).toList();
        // Surviving diagnostics first: an uncertain server issue then follows the one that is still there.
        List<Integer> order = new ArrayList<>();
        addOlder(order, true);
        addOlder(order, false);
        int[] twins = IssuePairing.pair(server, order.stream().map(older::get).toList(),
            IssuePairing.Rest.IN_ORDER_IF_ALL_FIT);
        boolean[] taken = wasThere.clone();
        for (int index = 0; index < twins.length; index++)
        {
            if (twins[index] >= 0)
            {
                int old = order.get(twins[index]);
                follow[index] = newOfOld[old] >= 0 ? newOfOld[old] : findOnRewrittenLine(older.get(old), taken);
            }
        }
        return follow;
    }

    private void addOlder(List<Integer> order, boolean surviving)
    {
        for (int index = 0; index < newOfOld.length; index++)
        {
            if (newOfOld[index] >= 0 == surviving)
            {
                order.add(index);
            }
        }
    }

    private int findOnRewrittenLine(SonarIssue old, boolean[] taken)
    {
        if (old.line() <= 0 || !oldToNew.from().has(old.line()))
        {
            return GONE;
        }
        for (int index = 0; index < taken.length; index++)
        {
            SonarIssue candidate = newer.issues().get(index);
            if (!taken[index] && candidate.ruleKey().equals(old.ruleKey())
                && candidate.message().equals(old.message()) && newer.text().has(candidate.line())
                && oldToNew.map().sameHunk(old.line(), candidate.line()))
            {
                taken[index] = true;
                return index;
            }
        }
        return GONE;
    }
}
