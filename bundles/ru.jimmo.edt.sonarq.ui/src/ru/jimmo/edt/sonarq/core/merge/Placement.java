/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * Where an issue is in another version of the text.
 *
 * @param place the place, or {@code null} when the code of the issue was deleted
 * @param issue the issue with the line, range and anchor of that place, not {@code null}
 */
record Placement(IssuePlace place, SonarIssue issue)
{
    static Placement line(SonarIssue moved)
    {
        return new Placement(IssuePlace.LINE, moved);
    }

    static Placement file(SonarIssue issue)
    {
        return new Placement(IssuePlace.FILE, issue);
    }

    /** Places an issue at its own line of the text it was reported on. */
    static Placement verified(SonarIssue issue)
    {
        return issue.line() > 0 ? line(issue) : file(issue);
    }

    static Placement reported(SonarIssue issue)
    {
        return new Placement(issue.line() > 0 ? IssuePlace.REPORTED : IssuePlace.FILE, issue);
    }

    static Placement unknown(SonarIssue issue)
    {
        return new Placement(IssuePlace.UNKNOWN, issue.movedTo(0, null, null));
    }

    static Placement deleted(SonarIssue issue)
    {
        return new Placement(null, issue);
    }

    /**
     * @return whether the issue has a verified place: a line, or the file as a whole
     */
    boolean known()
    {
        return place == IssuePlace.LINE || place == IssuePlace.FILE;
    }

    /**
     * @return whether the code of the issue is gone
     */
    boolean isDeleted()
    {
        return place == null;
    }

    /**
     * Applies this place to another report of the same issue.
     *
     * @param other the other report, not {@code null}
     * @return the placement of {@code other}, never {@code null}
     */
    Placement of(SonarIssue other)
    {
        return new Placement(place, other.movedTo(issue.line(), issue.range(), issue.lineAnchor()));
    }
}
