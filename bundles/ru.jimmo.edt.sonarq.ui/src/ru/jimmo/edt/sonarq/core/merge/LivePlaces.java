/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.List;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/** The places of the live diagnostics in the current text, which may be newer than the text they are about. */
final class LivePlaces
{
    private final List<Placement> places;

    private final boolean outdated;

    /**
     * @param live the live result, or {@code null} when there is none
     * @param text the current text, or {@code null} when it is not known
     */
    LivePlaces(LiveAnalysis live, SourceText text)
    {
        if (live == null || text == null)
        {
            this.places = List.of();
            this.outdated = false;
            return;
        }
        Relocator relocator = new Relocator(live.text(), text);
        this.outdated = !live.text().sameLines(text);
        this.places = live.issues().stream().map(relocator::place).toList();
    }

    /**
     * @return whether the diagnostics are about an older text, so that their places prove little
     */
    boolean outdated()
    {
        return outdated;
    }

    Placement at(int index)
    {
        return places.get(index);
    }

    int size()
    {
        return places.size();
    }

    /**
     * @param index the index of a diagnostic
     * @return the diagnostic at its current place, or {@code null} when the place is not known
     */
    SonarIssue placedIssue(int index)
    {
        Placement placement = places.get(index);
        return placement.known() ? placement.issue() : null;
    }
}
