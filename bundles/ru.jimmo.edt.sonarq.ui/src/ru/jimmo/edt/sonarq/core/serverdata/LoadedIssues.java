/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Objects;
import java.util.Optional;

/**
 * The result of loading a scope.
 *
 * @param scope the scope, not {@code null}
 * @param baseline the issues of the branch, not {@code null}
 * @param mergeRequest the issues of the merge request, or {@code null} when the scope has none
 */
public record LoadedIssues(ServerScope scope, LoadedLayer baseline, LoadedLayer mergeRequest)
{
    /** Requires the scope and the baseline. */
    public LoadedIssues
    {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(baseline);
    }

    /**
     * @return the issues of the merge request, empty when the scope has none
     */
    public Optional<LoadedLayer> mergeRequestLayer()
    {
        return Optional.ofNullable(mergeRequest);
    }
}
