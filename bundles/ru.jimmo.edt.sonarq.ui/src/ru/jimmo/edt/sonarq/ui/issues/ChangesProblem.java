/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import ru.jimmo.edt.sonarq.core.scope.LocalChanges;

/** Why the changes of the user are not known. */
public enum ChangesProblem
{
    /** They are known, or the reason is not. */
    NONE,
    /** They are being determined. */
    CALCULATING,
    /** The project is not in a git repository. */
    NO_GIT,
    /** There is no branch to compare with. */
    NO_BASE,
    /** Nothing is committed yet. */
    NO_COMMITS,
    /** The local history does not reach the common commit with the base branch. */
    SHALLOW_CLONE,
    /** The branch has no common history with the base branch. */
    NO_COMMON_HISTORY,
    /** Reading the repository failed. */
    FAILED;

    /**
     * @param problem why git did not give the changes, or {@code null} when it did
     * @return the reason to show, never {@code null}
     */
    public static ChangesProblem of(LocalChanges.Problem problem)
    {
        return switch (problem)
        {
            case null -> NONE;
            case NO_REPOSITORY -> NO_GIT;
            case NO_COMMITS -> NO_COMMITS;
            case NO_BASE_BRANCH -> NO_BASE;
            case SHALLOW_CLONE -> SHALLOW_CLONE;
            case NO_MERGE_BASE -> NO_COMMON_HISTORY;
            case UNREADABLE -> FAILED;
        };
    }
}
