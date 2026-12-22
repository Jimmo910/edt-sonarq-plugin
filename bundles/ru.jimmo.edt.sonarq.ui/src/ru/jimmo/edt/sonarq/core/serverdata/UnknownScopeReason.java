/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

/** Why the analysed scope cannot be told. */
public enum UnknownScopeReason
{
    /** The server did not name its edition, so it is not known whether it has branches. */
    EDITION_UNKNOWN,
    /** The branches could not be read. */
    BRANCHES_UNAVAILABLE,
    /** The merge requests could not be read. */
    MERGE_REQUESTS_UNAVAILABLE,
    /** The server names no main branch. */
    MAIN_BRANCH_UNKNOWN
}
