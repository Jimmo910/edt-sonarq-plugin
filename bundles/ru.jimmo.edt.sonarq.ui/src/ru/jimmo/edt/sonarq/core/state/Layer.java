/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

/** The two sources of server issues. */
public enum Layer
{
    /** The full unresolved list of one analysed branch. */
    BASELINE,
    /** The issues of the merge request. */
    MERGE_REQUEST
}
