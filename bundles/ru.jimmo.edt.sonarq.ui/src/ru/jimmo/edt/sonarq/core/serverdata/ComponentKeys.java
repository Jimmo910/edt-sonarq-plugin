/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.List;
import java.util.regex.Pattern;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/** Brings the component keys of a branch and of a merge request to the form of the main branch. */
final class ComponentKeys
{
    /** What some old servers add to the key of a component outside the main branch. */
    private static final Pattern SCOPE_SUFFIX = Pattern.compile(":(?:PULL_REQUEST|BRANCH):.*$"); //$NON-NLS-1$

    private ComponentKeys()
    {
    }

    /**
     * @param issues the issues as the server sent them, not {@code null}
     * @param projectKey the project key, which is left as it is, not {@code null}
     * @return the issues with keys of the form {@code project:path}, or {@code project} for an issue of the whole
     *     project, never {@code null}
     */
    static List<SonarIssue> withoutScope(List<SonarIssue> issues, String projectKey)
    {
        return issues.stream().map(issue -> withoutScope(issue, projectKey)).toList();
    }

    private static SonarIssue withoutScope(SonarIssue issue, String projectKey)
    {
        String key = issue.componentKey();
        if (!key.startsWith(projectKey))
        {
            return issue;
        }
        String tail = key.substring(projectKey.length());
        String cleaned = SCOPE_SUFFIX.matcher(tail).replaceFirst(""); //$NON-NLS-1$
        return cleaned.length() == tail.length() ? issue
            : new SonarIssue(issue.key(), issue.ruleKey(), issue.severity(), issue.type(), projectKey + cleaned,
                issue.message(), issue.line(), issue.lineAnchor(), issue.range(), issue.lineHash());
    }
}
