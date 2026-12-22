/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

/** Whether an issue is new compared with the text the server analysed. */
public enum Novelty
{
    /** The server knows the issue. */
    KNOWN,
    /** The issue was introduced by the local changes. */
    NEW,
    /** The live analysis reports the issue, but there is not enough data to tell whether it is new. */
    UNVERIFIED
}
