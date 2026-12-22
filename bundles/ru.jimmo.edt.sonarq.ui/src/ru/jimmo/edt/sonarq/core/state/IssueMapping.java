/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.util.Objects;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.mapping.ComponentPathMapper;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * How server components correspond to files of the workspace project.
 *
 * @param projectKey the SonarQube project key, not {@code null}
 * @param pathPrefix the directory of the workspace project in the repository, may be empty, not {@code null}
 */
public record IssueMapping(String projectKey, String pathPrefix)
{
    /** Rejects {@code null}. */
    public IssueMapping
    {
        Objects.requireNonNull(projectKey);
        Objects.requireNonNull(pathPrefix);
    }

    /**
     * @param issue the issue, not {@code null}
     * @return the project-relative path of its file, or empty when it has no file in the workspace project
     */
    Optional<String> pathOf(SonarIssue issue)
    {
        return ComponentPathMapper.toProjectRelativePath(issue.componentKey(), projectKey, pathPrefix);
    }

    /**
     * @param issue an issue without a file in the workspace project, not {@code null}
     * @return the kind of its place, never {@code null}
     */
    IssuePlace placeWithoutFile(SonarIssue issue)
    {
        return projectKey.equals(issue.componentKey()) ? IssuePlace.PROJECT : IssuePlace.OUTSIDE;
    }
}
