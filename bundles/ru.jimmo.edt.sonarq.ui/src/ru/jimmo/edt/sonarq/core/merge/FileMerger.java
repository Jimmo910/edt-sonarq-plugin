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
import java.util.function.BiPredicate;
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
        this.livePlaces = new LivePlaces(live, text, stale);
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
    public static List<MergedIssue> mergeWithoutFile(List<SonarIssue> baseline, List<SonarIssue> mergeRequest,
        Function<SonarIssue, IssuePlace> placeOf)
    {
        return LayerJoin.join(withoutFile(baseline, false, placeOf), withoutFile(mergeRequest, true, placeOf))
            .stream().map(issue -> issue.toMerged(null)).toList();
    }

    private static List<ShownIssue> withoutFile(List<SonarIssue> issues, boolean inMergeRequest,
        Function<SonarIssue, IssuePlace> placeOf)
    {
        return issues.stream().map(issue -> new ShownIssue(issue, null, new Placement(placeOf.apply(issue), issue),
            IssuePairing.NONE, inMergeRequest ? issue.key() : null, false)).toList();
    }

    /** All code of a deleted file is gone, which needs no confirmation by the engine. */
    private static FileIssues deleted(FileMergeInput input)
    {
        LivePlaces none = new LivePlaces(null, null, false);
        List<SonarIssue> fixed = new ArrayList<>();
        List<ShownIssue> baseline = input.baseline() == null ? List.of()
            : new LayerMerge(input.baseline(), false, null, null, none).shown();
        List<ShownIssue> mergeRequest = input.mergeRequest() == null ? List.of()
            : new LayerMerge(input.mergeRequest(), true, null, null, none).shown();
        LayerJoin.join(baseline, mergeRequest).forEach(issue -> fixed.add(issue.server()));
        return new FileIssues(input.path(), null, List.of(), fixed, LiveState.NOT_ANALYSED, LiveMode.NONE, false,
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
        return new FileIssues(input.path(), text, issues, LayerJoin.joinFixed(baseline, mergeRequest), state(),
            mode(), stale, SeverityCounts.of(issues));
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
        claimUnknown(server, claimed, this::sameCode);
        claimUnknown(server, claimed, this::sameRewrittenHunk);
        return claimed;
    }

    /** Gives server issues without a place the place of a live diagnostic when the two match only each other. */
    private void claimUnknown(List<ShownIssue> server, boolean[] claimed, BiPredicate<ShownIssue, SonarIssue> test)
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
                    && candidate.ruleKey().equals(issue.server().ruleKey()) && test.test(issue, candidate))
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
                issues.get(0).claimPlace(index, livePlaces.at(index), stale);
                claimed[index] = true;
            }
        });
    }

    private boolean sameCode(ShownIssue issue, SonarIssue candidate)
    {
        String hash = issue.layer().hashOf(issue.server());
        return !hash.isEmpty() && hash.equals(text.hash(candidate.line()));
    }

    /** Applies only without a comparison; with one, the live results already told where the issue went. */
    private boolean sameRewrittenHunk(ShownIssue issue, SonarIssue candidate)
    {
        LayerMerge layer = issue.layer();
        SonarIssue server = issue.server();
        return !layer.covers(server.ruleKey()) && layer.toCurrent() != null
            && LayerComparison.agrees(server, layer.layer().analysed().text())
            && server.message().equals(candidate.message())
            && layer.toCurrent().map().sameHunk(server.line(), candidate.line());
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
            Novelty novelty = claimed[index] || placement.isDeleted() ? Novelty.KNOWN : novelty(index, placement);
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
     * @param placement its current place, not {@code null}
     * @return {@link Novelty#KNOWN} when it must not be shown, never {@code null}
     */
    private Novelty novelty(int index, Placement placement)
    {
        if (baseline == null && mergeRequest == null)
        {
            return Novelty.UNVERIFIED;
        }
        String rule = live.issues().get(index).ruleKey();
        List<LayerMerge> compared = layers().filter(layer -> layer.covers(rule)).toList();
        if (compared.isEmpty())
        {
            return !awaitsAnalysedText() && isOnChangedLine(placement) ? Novelty.UNVERIFIED : Novelty.KNOWN;
        }
        if (compared.stream().anyMatch(layer -> layer.comparison().wasThere(index)))
        {
            // The server saw this code. Its silence means "resolved there" only if its lists are complete.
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

    private boolean isOnChangedLine(Placement placement)
    {
        LayerMerge known = latest().toCurrent() != null ? latest() : baseline;
        LineMap map = known != null && known.toCurrent() != null ? known.toCurrent().map() : null;
        if (map == null && input.changedLines() == null)
        {
            return false;
        }
        return switch (placement.place())
        {
            case LINE -> map != null ? map.isChanged(placement.issue().line())
                : input.changedLines().contains(placement.issue().line());
            case FILE -> map != null ? map.hasChanges() : !input.changedLines().isEmpty();
            // The line was rewritten after the live analysis.
            default -> true;
        };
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
