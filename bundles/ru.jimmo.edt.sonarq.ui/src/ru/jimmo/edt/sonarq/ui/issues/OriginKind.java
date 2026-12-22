/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/** Where an issue comes from and how far it can be trusted, as the list shows it. */
public enum OriginKind
{
    /** Reported by the server. */
    SERVER,
    /** Found by the check of the whole project on this computer. */
    CHECK,
    /** Found by the live analysis, the server does not know it. */
    LIVE,
    /** Found by the live analysis, but it is not known whether it is new. */
    UNVERIFIED,
    /** The result belongs to an older text or to an earlier list of the server. */
    STALE
}
