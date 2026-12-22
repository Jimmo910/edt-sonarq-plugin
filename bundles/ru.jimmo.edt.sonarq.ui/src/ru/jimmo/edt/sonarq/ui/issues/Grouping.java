/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/** How the rows of the list are grouped. */
public enum Grouping
{
    /** By module. */
    MODULE,
    /** By rule, the most frequent first. */
    RULE,
    /** By severity, the most severe first. */
    SEVERITY,
    /** A flat list, the most severe first. */
    NONE
}
