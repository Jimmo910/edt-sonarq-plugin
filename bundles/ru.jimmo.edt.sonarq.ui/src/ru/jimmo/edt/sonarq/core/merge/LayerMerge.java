/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.ArrayList;
import java.util.List;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/** The merge of one server layer of a file: which of its issues stay, and where. */
final class LayerMerge
{
    private final ServerLayer layer;

    private final SourceText text;

    /** From the analysed to the current text, {@code null} when one of them is not known. */
    private final Relocator toCurrent;

    /** {@code null} when there is nothing to compare. */
    private final LayerComparison comparison;

    /** From the analysed text to the text of the live result, {@code null} when one of them is not known. */
    private final Relocator toLive;

    private final List<ShownIssue> shown = new ArrayList<>();

    private final List<SonarIssue> hidden = new ArrayList<>();

    /**
     * @param layer the server issues of the file, not {@code null}
     * @param inMergeRequest whether they belong to the merge request
     * @param text the current text, or {@code null} when it is not known
     * @param live the live result, or {@code null} when there is none
     * @param livePlaces the current places of the live diagnostics, not {@code null}
     */
    LayerMerge(ServerLayer layer, boolean inMergeRequest, SourceText text, LiveAnalysis live,
        LivePlaces livePlaces)
    {
        this.layer = layer;
        this.text = text;
        SourceText analysed = layer.analysed().text();
        this.toCurrent = analysed != null && text != null ? new Relocator(analysed, text) : null;
        if (toCurrent == null || live == null)
        {
            this.toLive = null;
        }
        else
        {
            this.toLive = live.text().sameLines(text) ? toCurrent : new Relocator(analysed, live.text());
        }
        this.comparison = live != null ? LayerComparison.of(layer, live, toLive) : null;
        for (int index = 0; index < layer.issues().size(); index++)
        {
            add(index, inMergeRequest, livePlaces);
        }
    }

    ServerLayer layer()
    {
        return layer;
    }

    Relocator toCurrent()
    {
        return toCurrent;
    }

    Relocator toLive()
    {
        return toLive;
    }

    LayerComparison comparison()
    {
        return comparison;
    }

    boolean covers(String ruleKey)
    {
        return comparison != null && comparison.covers(ruleKey);
    }

    List<ShownIssue> shown()
    {
        return shown;
    }

    /**
     * @return the issues the current text does not have, never {@code null}
     */
    List<SonarIssue> hidden()
    {
        return hidden;
    }

    private void add(int index, boolean inMergeRequest, LivePlaces livePlaces)
    {
        SonarIssue issue = layer.issues().get(index);
        Placement own = place(issue);
        int live = comparison != null ? comparison.follow(index) : LayerComparison.NOT_COMPARED;
        if (live == LayerComparison.GONE && !isRestored(issue))
        {
            hidden.add(issue);
            return;
        }
        Placement livePlace = live >= 0 ? livePlaces.at(live) : null;
        // The way from the analysed to the current text proves more than one by way of an older text.
        boolean useLive = livePlace != null && livePlace.known() && !(livePlaces.outdated() && own.known());
        if (!useLive && own.isDeleted())
        {
            hidden.add(issue);
            return;
        }
        shown.add(new ShownIssue(issue, this, useLive ? livePlace.of(issue) : own,
            Math.max(live, IssuePairing.NONE), inMergeRequest ? issue.key() : null,
            layer.listed().isUnconfirmed(issue), useLive && livePlaces.outdated()));
    }

    private Placement place(SonarIssue issue)
    {
        if (text == null)
        {
            return Placement.reported(issue);
        }
        // An issue on the analysed text implies that this text is known.
        Placement placement = layer.isOnAnalysedText(issue) ? toCurrent.place(issue)
            : Relocator.placeByEvidence(issue, text);
        boolean pending = layer.analysed().presence() == AnalysedFile.Presence.PENDING;
        return pending && placement.place() == IssuePlace.UNKNOWN ? Placement.reported(issue) : placement;
    }

    /**
     * Tells whether a line that was rewritten in the text of the outdated live result is back in the current
     * text, which makes the result's "fixed" worthless.
     */
    private boolean isRestored(SonarIssue issue)
    {
        return toLive != toCurrent && issue.line() > 0 && toLive.map().newLineOf(issue.line()) == 0
            && toCurrent.map().newLineOf(issue.line()) > 0;
    }
}
