/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.util.Set;

/**
 * The files changed by the user. An issue the local text does not have is fixed by him only in these files.
 *
 * @param known {@code false} when the changes could not be determined, which is not the same as "no changes"
 * @param paths the project-relative paths, deleted files included; empty when unknown, not {@code null}
 */
public record ChangeScope(boolean known, Set<String> paths)
{
    /** Copies the set. */
    public ChangeScope
    {
        paths = Set.copyOf(paths);
    }

    /**
     * @param paths the changed files, not {@code null}
     * @return a known scope, never {@code null}
     */
    public static ChangeScope of(Set<String> paths)
    {
        return new ChangeScope(true, paths);
    }

    /**
     * @return the scope for changes that could not be determined, never {@code null}
     */
    public static ChangeScope unknown()
    {
        return new ChangeScope(false, Set.of());
    }
}
