/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

/** What {@link ProjectIssues} did with a result. */
public enum Acceptance
{
    /** The result is in use. */
    ACCEPTED,
    /** The result was dropped: something it depends on has changed since it was requested. */
    OUTDATED,
    /** The result is less complete than the current data, which was kept and marked as stale. */
    KEPT_CURRENT
}
