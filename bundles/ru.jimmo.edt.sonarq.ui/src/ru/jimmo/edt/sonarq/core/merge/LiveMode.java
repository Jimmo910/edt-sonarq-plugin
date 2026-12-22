/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

/** How the live result of a file was compared with the server's data. */
public enum LiveMode
{
    /** There is no live result. */
    NONE,
    /** The live results of the analysed and of the current text were compared. */
    COMPARED,
    /** The analysed text has no live result: live issues are shown on changed lines, nothing is removed. */
    CHANGED_LINES,
    /** There is nothing to compare with, and the changed lines are unknown: live issues are not shown. */
    NOT_COMPARABLE,
    /** There is no server data at all: every live issue is shown. */
    STANDALONE
}
