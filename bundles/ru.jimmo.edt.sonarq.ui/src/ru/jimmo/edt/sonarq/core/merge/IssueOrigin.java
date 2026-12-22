/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

/** Who reported an issue. */
public enum IssueOrigin
{
    /** The SonarQube server. */
    SERVER,
    /** The live analysis of the local text. */
    LIVE
}
