/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/** A server issue on its way to the merged list. */
final class ShownIssue
{
    private final SonarIssue server;

    private final LayerMerge layer;

    private Placement placement;

    private int liveIndex;

    private String mergeRequestKey;

    private boolean unconfirmed;

    /** Whether the place comes from a live result of an older text. */
    private boolean outdatedPlace;

    /**
     * @param server the issue as the server reported it, not {@code null}
     * @param layer the layer it comes from, {@code null} when it has no file
     * @param placement its place, not {@code null}
     * @param liveIndex the index of the live diagnostic of the same issue, or {@link IssuePairing#NONE}
     * @param mergeRequestKey the key in the merge request, or {@code null}
     * @param unconfirmed whether the last list of the server lacks the issue without proving it resolved
     * @param outdatedPlace whether the place comes from a live result of an older text
     */
    ShownIssue(SonarIssue server, LayerMerge layer, Placement placement, int liveIndex, String mergeRequestKey,
        boolean unconfirmed, boolean outdatedPlace)
    {
        this.server = server;
        this.layer = layer;
        this.placement = placement;
        this.liveIndex = liveIndex;
        this.mergeRequestKey = mergeRequestKey;
        this.unconfirmed = unconfirmed;
        this.outdatedPlace = outdatedPlace;
    }

    SonarIssue server()
    {
        return server;
    }

    LayerMerge layer()
    {
        return layer;
    }

    Placement placement()
    {
        return placement;
    }

    int liveIndex()
    {
        return liveIndex;
    }

    boolean unknownPlace()
    {
        return placement.place() == IssuePlace.UNKNOWN;
    }

    /**
     * @return whether a merge request issue was already joined to this one, or it is one itself
     */
    boolean inMergeRequest()
    {
        return mergeRequestKey != null;
    }

    /**
     * Records the live diagnostic of the same issue.
     *
     * @param index its index
     */
    void claim(int index)
    {
        liveIndex = index;
    }

    /**
     * Takes the place of the live diagnostic of the same issue.
     *
     * @param index its index
     * @param place its placement, not {@code null}
     * @param outdated whether the diagnostic is about an older text
     */
    void claimPlace(int index, Placement place, boolean outdated)
    {
        outdatedPlace = outdated;
        liveIndex = index;
        placement = place.of(server);
    }

    /**
     * Marks this issue as a part of the merge request.
     *
     * @param other the same issue in the merge request, not {@code null}
     */
    void join(ShownIssue other)
    {
        mergeRequestKey = other.mergeRequestKey;
        unconfirmed &= other.unconfirmed;
        if (unknownPlace() && !other.unknownPlace()
            || outdatedPlace && !other.outdatedPlace && other.placement.known())
        {
            outdatedPlace = other.outdatedPlace;
            placement = other.placement.of(server);
        }
        if (liveIndex < 0)
        {
            liveIndex = other.liveIndex;
        }
    }

    /**
     * An unfinished live analysis does not make the issue outdated, because the server still reports it; only a place
     * taken from an older live result does.
     *
     * @param path the path of the current file, {@code null} when the issue has no file
     * @return the merged issue, never {@code null}
     */
    MergedIssue toMerged(String path)
    {
        return new MergedIssue(new IssueId(IssueOrigin.SERVER, server.key()), path, placement.issue(),
            IssueOrigin.SERVER, placement.place(), Math.max(0, server.line()), mergeRequestKey, Novelty.KNOWN,
            unconfirmed || outdatedPlace);
    }
}
