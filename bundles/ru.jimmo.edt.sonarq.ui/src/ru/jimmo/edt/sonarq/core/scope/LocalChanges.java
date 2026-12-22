/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import ru.jimmo.edt.sonarq.core.state.ChangeScope;

/**
 * The files of a workspace project the user changed since the merge base with the base branch.
 *
 * @param problem why the changes are not known, or {@code null} when they are
 * @param mergeBase the hash of the merge base, or {@code null} when it is not known
 * @param files the changed files by path, sorted; empty when they are not known, not {@code null}
 */
public record LocalChanges(Problem problem, String mergeBase, Map<String, LocalChange> files)
{
    /** Why the changes are not known. */
    public enum Problem
    {
        /** The project is not in a git working tree. */
        NO_REPOSITORY,
        /** Nothing is committed yet. */
        NO_COMMITS,
        /** The base branch is neither a branch of "origin" nor a local one. */
        NO_BASE_BRANCH,
        /** The repository is a shallow clone without the merge base. */
        SHALLOW_CLONE,
        /** The branches have no common history. */
        NO_MERGE_BASE,
        /** The repository cannot be read. */
        UNREADABLE
    }

    /** Copies the files. */
    public LocalChanges
    {
        files = Collections.unmodifiableMap(new TreeMap<>(files));
    }

    static LocalChanges unknown(Problem problem)
    {
        return new LocalChanges(problem, null, Map.of());
    }

    /**
     * @return whether the changes are known; if not, that does not mean there are none
     */
    public boolean isKnown()
    {
        return problem == null;
    }

    /**
     * @return the paths for the "my changes" filter with the old paths of renamed files, never {@code null}
     */
    public ChangeScope toChangeScope()
    {
        if (!isKnown())
        {
            return ChangeScope.unknown();
        }
        Set<String> paths = new HashSet<>(files.keySet());
        files.values().stream().filter(file -> file.kind() == LocalChange.Kind.RENAMED)
            .forEach(file -> paths.add(file.oldPath()));
        return ChangeScope.of(paths);
    }
}
