/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * One issue of the reconciled list.
 *
 * @param id the identity, not {@code null}
 * @param path the project-relative path of the current file, or {@code null} for {@link IssuePlace#PROJECT}
 *     and {@link IssuePlace#OUTSIDE}
 * @param issue the issue at its current place, not {@code null}. With {@link IssuePlace#UNKNOWN} its line is
 *     {@code 0} and its range and anchor are empty, so no consumer can mark or edit a wrong line
 * @param origin who reported the issue, not {@code null}
 * @param place what is known about the place, not {@code null}
 * @param analysedLine the line in the text the server or the engine analysed, {@code 0} when there is none; a
 *     hint for the user only
 * @param mergeRequestKey the key of the issue in the merge request, or {@code null} when it is not part of it
 * @param novelty whether the issue is new, not {@code null}
 * @param stale whether a live issue comes from a result of an older text, or an issue of the server from an earlier
 *     list, while the last one was incomplete and lacks it, or whether its place comes from a result of an older text
 */
public record MergedIssue(IssueId id, String path, SonarIssue issue, IssueOrigin origin, IssuePlace place,
    int analysedLine, String mergeRequestKey, Novelty novelty, boolean stale)
{
    /**
     * @return {@code true} when the merge request contains this issue
     */
    public boolean inMergeRequest()
    {
        return mergeRequestKey != null;
    }
}
