/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * Reconciles the server issues of one file with the local text and the live analysis.
 *
 * <p>The live result never replaces the server's list. Only the difference between two live results counts: of
 * the text the server analysed and of the local one. What the old text has and the local one has not is hidden,
 * what only the local text has is added, everything else stays and moves to its current line. Where the data is
 * not sufficient, an issue is shown rather than hidden.
 */
public final class FileMerger
{
    private static final Comparator<MergedIssue> ORDER = Comparator
        .comparing((MergedIssue merged) -> merged.place() == IssuePlace.UNKNOWN)
        .thenComparingInt(merged -> merged.issue().line())
        .thenComparing(merged -> merged.issue().ruleKey());

    private final FileMergeInput input;

    private final SourceText text;

    /** The usable live result, {@code null} when there is none. */
    private final LiveAnalysis live;

    private final boolean stale;

    private final LivePlaces livePlaces;

    /** {@code null} when the layer is not loaded. */
    private final LayerMerge baseline;

    /** {@code null} when there is no merge request. */
    private final LayerMerge mergeRequest;

    private FileMerger(FileMergeInput input)
    {
        this.input = input;
        this.text = input.text();
        this.live = usableLive(input);
        this.stale = live != null && (input.liveState() != LiveState.COMPLETE || !live.text().sameLines(text)
            || layers(input).anyMatch(layer -> layer.analysed().liveState() == LiveState.STALE));
        this.livePlaces = new LivePlaces(live, text);
        this.baseline = merge(input.baseline(), false);
        this.mergeRequest = merge(input.mergeRequest(), true);
    }

    /**
     * Merges one file.
     *
     * @param input the inputs, not {@code null}
     * @return the reconciled issues, never {@code null}
     */
    public static FileIssues merge(FileMergeInput input)
    {
        return input.deleted() ? deleted(input) : new FileMerger(input).run();
    }

    /**
     * Merges issues that belong to no file of the workspace project.
     *
     * @param baseline the issues of the analysed branch, not {@code null}
     * @param mergeRequest the issues of the merge request, not {@code null}
     * @param placeOf tells {@link IssuePlace#PROJECT} from {@link IssuePlace#OUTSIDE}, not {@code null}
     * @return the merged issues, never {@code null}
     */
    public static List<MergedIssue> mergeWithoutFile(ListedIssues baseline, ListedIssues mergeRequest,
        Function<SonarIssue, IssuePlace> placeOf)
    {
        return LayerJoin.join(withoutFile(baseline, false, placeOf), withoutFile(mergeRequest, true, placeOf))
            .stream().map(issue -> issue.toMerged(null)).toList();
    }

    private static List<ShownIssue> withoutFile(ListedIssues listed, boolean inMergeRequest,
        Function<SonarIssue, IssuePlace> placeOf)
    {
        return listed.all().stream().map(issue -> new ShownIssue(issue, null,
            new Placement(placeOf.apply(issue), issue), IssuePairing.NONE, inMergeRequest ? issue.key() : null,
            listed.isUnconfirmed(issue), false)).toList();
    }

    /** All code of a deleted file is gone, which needs no confirmation by the engine. */
    private static FileIssues deleted(FileMergeInput input)
    {
        ServerLayer baseline = input.baseline();
        ServerLayer mergeRequest = input.mergeRequest();
        List<SonarIssue> hidden = LayerJoin.joinHidden(baseline, baseline != null ? baseline.issues() : List.of(),
            mergeRequest, mergeRequest != null ? mergeRequest.issues() : List.of());
        return new FileIssues(input.path(), null, List.of(), hidden, LiveState.NOT_ANALYSED, LiveMode.NONE, false,
            SeverityCounts.ZERO);
    }

    private static Stream<ServerLayer> layers(FileMergeInput input)
    {
        return Stream.of(input.baseline(), input.mergeRequest()).filter(Objects::nonNull);
    }

    /**
     * Picks the live result to work with. An outdated one is worthless once the user is back at the analysed
     * text, where nothing differs from what the server saw.
     */
    private static LiveAnalysis usableLive(FileMergeInput input)
    {
        LiveAnalysis live = input.live();
        if (live == null || input.text() == null || live.text().sameLines(input.text()))
        {
            return input.text() == null ? null : live;
        }
        ServerLayer latest = input.mergeRequest() != null ? input.mergeRequest() : input.baseline();
        SourceText analysed = latest != null ? latest.analysed().text() : null;
        return analysed != null && analysed.sameLines(input.text()) ? null : live;
    }

    private LayerMerge merge(ServerLayer layer, boolean inMergeRequest)
    {
        return layer != null ? new LayerMerge(layer, inMergeRequest, text, live, livePlaces) : null;
    }

    private FileIssues run()
    {
        List<ShownIssue> server = LayerJoin.join(baseline != null ? baseline.shown() : List.of(),
            mergeRequest != null ? mergeRequest.shown() : List.of());
        List<MergedIssue> additions = live != null ? additions(claim(server)) : List.of();
        List<MergedIssue> issues = new ArrayList<>();
        server.forEach(issue -> issues.add(issue.toMerged(input.path())));
        issues.addAll(additions);
        issues.sort(ORDER);
        List<SonarIssue> hidden = LayerJoin.joinHidden(input.baseline(),
            baseline != null ? baseline.hidden() : List.of(), input.mergeRequest(),
            mergeRequest != null ? mergeRequest.hidden() : List.of());
        return new FileIssues(input.path(), text, issues, hidden, state(), mode(), stale, SeverityCounts.of(issues));
    }

    /**
     * Finds the live diagnostics that report an issue the server knows.
     *
     * @param server the server issues to show, updated in place, not {@code null}
     * @return for every live diagnostic whether it is represented by a server issue, never {@code null}
     */
    private boolean[] claim(List<ShownIssue> server)
    {
        boolean[] claimed = new boolean[livePlaces.size()];
        for (ShownIssue issue : server)
        {
            if (issue.liveIndex() >= 0)
            {
                claimed[issue.liveIndex()] = true;
            }
        }
        List<SonarIssue> placed = server.stream()
            .map(issue -> issue.liveIndex() < 0 && issue.placement().known() ? issue.placement().issue() : null)
            .toList();
        List<SonarIssue> free = new ArrayList<>();
        for (int index = 0; index < claimed.length; index++)
        {
            free.add(claimed[index] ? null : livePlaces.placedIssue(index));
        }
        int[] pairs = IssuePairing.pair(placed, free, IssuePairing.Rest.IN_ORDER);
        for (int index = 0; index < pairs.length; index++)
        {
            if (pairs[index] >= 0)
            {
                server.get(index).claim(pairs[index]);
                claimed[pairs[index]] = true;
            }
        }
        claimUnknown(server, claimed);
        return claimed;
    }

    /**
     * Gives server issues on rewritten lines the place of a live diagnostic when the two match only each other. Equal
     * code alone proves nothing: it may be a copy of the reported line.
     */
    private void claimUnknown(List<ShownIssue> server, boolean[] claimed)
    {
        Map<Integer, List<ShownIssue>> matches = new HashMap<>();
        for (ShownIssue issue : server)
        {
            if (!issue.unknownPlace() || issue.liveIndex() >= 0)
            {
                continue;
            }
            int only = IssuePairing.NONE;
            int count = 0;
            for (int index = 0; index < claimed.length; index++)
            {
                SonarIssue candidate = claimed[index] ? null : livePlaces.placedIssue(index);
                if (candidate != null && candidate.line() > 0
                    && candidate.ruleKey().equals(issue.server().ruleKey()) && isRewritten(issue, candidate))
                {
                    only = index;
                    count++;
                }
            }
            if (count > 0)
            {
                matches.computeIfAbsent(count == 1 ? only : IssuePairing.NONE, key -> new ArrayList<>()).add(issue);
            }
        }
        matches.remove(IssuePairing.NONE);
        matches.forEach((index, issues) ->
        {
            if (issues.size() == 1)
            {
                issues.get(0).claimPlace(index, livePlaces.at(index), livePlaces.outdated());
                claimed[index] = true;
            }
        });
    }

    /** Applies only without a comparison; with one, the live results already told where the issue went. */
    private boolean isRewritten(ShownIssue issue, SonarIssue candidate)
    {
        LayerMerge layer = issue.layer();
        SonarIssue server = issue.server();
        return !layer.covers(server.ruleKey()) && server.message().equals(candidate.message())
            && layer.layer().isOnAnalysedText(server)
            && layer.toCurrent().map().mayBeRewritten(server.line(), candidate.line());
    }

    private List<MergedIssue> additions(boolean[] claimed)
    {
        List<MergedIssue> additions = new ArrayList<>();
        Map<String, Integer> ordinals = new HashMap<>();
        for (int index = 0; index < claimed.length; index++)
        {
            SonarIssue diagnostic = live.issues().get(index);
            String fingerprint = fingerprint(diagnostic);
            int ordinal = ordinals.merge(fingerprint, 1, Integer::sum);
            Placement placement = livePlaces.at(index);
            Novelty novelty = claimed[index] || placement.isDeleted() ? Novelty.KNOWN : novelty(index);
            if (novelty != Novelty.KNOWN)
            {
                additions.add(new MergedIssue(new IssueId(IssueOrigin.LIVE, fingerprint + '\n' + ordinal),
                    input.path(), placement.issue(), IssueOrigin.LIVE, placement.place(),
                    Math.max(0, diagnostic.line()), null, novelty, stale));
            }
        }
        return additions;
    }

    private String fingerprint(SonarIssue diagnostic)
    {
        String code = live.text().has(diagnostic.line()) ? live.text().compact(diagnostic.line()) : ""; //$NON-NLS-1$
        return diagnostic.ruleKey() + '\n' + diagnostic.message() + '\n' + code;
    }

    /**
     * Decides whether a live diagnostic the server does not report is new.
     *
     * @param index its index
     * @return {@link Novelty#KNOWN} when it must not be shown, never {@code null}
     */
    private Novelty novelty(int index)
    {
        if (baseline == null && mergeRequest == null)
        {
            return Novelty.UNVERIFIED;
        }
        SonarIssue diagnostic = live.issues().get(index);
        List<LayerMerge> compared = layers().filter(layer -> layer.covers(diagnostic.ruleKey())).toList();
        if (compared.isEmpty())
        {
            return !awaitsAnalysedText() && isOnChangedLine(diagnostic) ? Novelty.UNVERIFIED : Novelty.KNOWN;
        }
        if (compared.stream().anyMatch(layer -> layer.comparison().wasThere(index)))
        {
            // The analysis saw this code. Its silence means "resolved" or "left out" only if its lists are complete.
            boolean complete = baseline != null && layers().allMatch(layer -> layer.layer().complete());
            return complete ? Novelty.KNOWN : Novelty.UNVERIFIED;
        }
        return compared.contains(latest()) ? Novelty.NEW : Novelty.UNVERIFIED;
    }

    private Stream<LayerMerge> layers()
    {
        return Stream.of(baseline, mergeRequest).filter(Objects::nonNull);
    }

    /** The layer closest to the local text. */
    private LayerMerge latest()
    {
        return mergeRequest != null ? mergeRequest : baseline;
    }

    private boolean awaitsAnalysedText()
    {
        return analysedState(latest().layer()) == LiveState.PENDING;
    }

    /**
     * Tells whether the text of the live result was changed at the line of a diagnostic. Later edits do not matter:
     * they need a live result of their own.
     */
    private boolean isOnChangedLine(SonarIssue diagnostic)
    {
        LayerMerge known = latest().toLive() != null ? latest() : baseline;
        LineMap map = known != null && known.toLive() != null ? known.toLive().map() : null;
        Set<Integer> changedLines = input.changedLines();
        if (map == null && changedLines == null)
        {
            return false;
        }
        int line = diagnostic.line();
        if (line <= 0)
        {
            return map != null ? map.hasChanges() : !changedLines.isEmpty();
        }
        return live.text().has(line) && (map != null ? map.isChanged(line) : changedLines.contains(line));
    }

    private LiveState state()
    {
        if (input.liveState() != LiveState.COMPLETE)
        {
            return input.liveState();
        }
        if (live == null)
        {
            return LiveState.PENDING;
        }
        if (!live.text().sameLines(text))
        {
            return LiveState.STALE;
        }
        List<LiveState> analysed = layers(input).map(this::analysedState).toList();
        if (analysed.contains(LiveState.PENDING))
        {
            return LiveState.PENDING;
        }
        return analysed.contains(LiveState.FAILED) ? LiveState.FAILED : LiveState.COMPLETE;
    }

    private LiveState analysedState(ServerLayer layer)
    {
        AnalysedFile analysed = layer.analysed();
        return switch (analysed.presence())
        {
            case PENDING -> LiveState.PENDING;
            case ABSENT, UNAVAILABLE -> LiveState.COMPLETE;
            case PRESENT -> analysed.analysis() == null ? analysed.liveState()
                : analysed.liveState() == LiveState.COMPLETE && analysed.analysis().engine().equals(live.engine())
                    ? LiveState.COMPLETE : LiveState.PENDING;
        };
    }

    private LiveMode mode()
    {
        if (live == null)
        {
            return LiveMode.NONE;
        }
        if (latest() == null)
        {
            return LiveMode.STANDALONE;
        }
        if (layers().anyMatch(layer -> layer.comparison() != null))
        {
            return LiveMode.COMPARED;
        }
        boolean linesKnown = input.changedLines() != null || layers().anyMatch(layer -> layer.toCurrent() != null);
        return linesKnown && !awaitsAnalysedText() ? LiveMode.CHANGED_LINES : LiveMode.NOT_COMPARABLE;
    }
}
