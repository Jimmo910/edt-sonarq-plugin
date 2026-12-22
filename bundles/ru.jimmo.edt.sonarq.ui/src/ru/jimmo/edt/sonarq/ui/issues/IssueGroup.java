/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.List;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;

/**
 * A group of rows.
 *
 * @param key identifies the group while the data changes, not {@code null}
 * @param title the name for the user, not {@code null}
 * @param detail the short rule key shown after a rule name, empty for other groups, not {@code null}
 * @param tooltip the exact path or rule key, not {@code null}
 * @param issues the rows, not {@code null}
 * @param expanded whether the rows are visible
 */
public record IssueGroup(String key, String title, String detail, String tooltip, List<MergedIssue> issues,
    boolean expanded)
{
    IssueGroup withExpansion(boolean newExpanded)
    {
        return new IssueGroup(key, title, detail, tooltip, issues, newExpanded);
    }
}
