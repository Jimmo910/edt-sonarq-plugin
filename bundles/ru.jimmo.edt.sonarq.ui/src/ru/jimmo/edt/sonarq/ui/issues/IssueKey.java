/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.merge.IssueId;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;

/**
 * Finds an issue in the project. The identity of a live issue is unique only inside its module.
 *
 * @param path the project-relative path of the module, or {@code null} for an issue without one
 * @param id the identity inside the module, not {@code null}
 */
public record IssueKey(String path, IssueId id)
{
    /**
     * @param issue an issue, not {@code null}
     * @return its key, never {@code null}
     */
    public static IssueKey of(MergedIssue issue)
    {
        return new IssueKey(issue.path(), issue.id());
    }

    /**
     * @param issue an issue, not {@code null}
     * @return whether this is its key
     */
    boolean matches(MergedIssue issue)
    {
        return id.equals(issue.id()) && Objects.equals(path, issue.path());
    }
}
