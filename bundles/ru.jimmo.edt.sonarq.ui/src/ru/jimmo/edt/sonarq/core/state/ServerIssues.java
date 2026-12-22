/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * The result of one server refresh.
 *
 * @param source names the analysed branch or the merge request; results of one source compete, a result of
 *     another source always replaces the current one. Not {@code null}
 * @param revision the analysed revision, or {@code null} when it is not known
 * @param issues the unresolved issues, not {@code null}
 * @param completeness how much of the list was read, not {@code null}
 * @param serverTotal the number of issues the server reported
 * @param loadedAt when the list was loaded, not {@code null}
 */
public record ServerIssues(String source, String revision, List<SonarIssue> issues, Completeness completeness,
    int serverTotal, Instant loadedAt)
{
    /** Copies the list. */
    public ServerIssues
    {
        Objects.requireNonNull(source);
        Objects.requireNonNull(completeness);
        issues = List.copyOf(issues);
    }
}
