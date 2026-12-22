/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

/** Whether the security hotspots are among the loaded issues. */
public enum HotspotState
{
    /** They are, as far as the list is complete. */
    LOADED,
    /** The token has no right to see them, or the server has no such request. */
    SKIPPED
}
