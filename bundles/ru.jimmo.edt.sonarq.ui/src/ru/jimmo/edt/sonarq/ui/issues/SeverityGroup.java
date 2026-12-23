/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.Arrays;

import ru.jimmo.edt.sonarq.core.merge.SeverityCounts;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.state.LayerStatus;

/** The severities as the view distinguishes them, the most severe first. */
public enum SeverityGroup
{
    /** Blocker issues. */
    BLOCKING,
    /** Critical issues. */
    CRITICAL,
    /** Major issues. */
    MAJOR,
    /** Minor and info issues. */
    OTHER;

    /**
     * @param severity the server's severity, not {@code null}
     * @return the group it belongs to, never {@code null}
     */
    public static SeverityGroup of(SonarSeverity severity)
    {
        return switch (severity)
        {
            case BLOCKER -> BLOCKING;
            case CRITICAL -> CRITICAL;
            case MAJOR -> MAJOR;
            case MINOR, INFO -> OTHER;
        };
    }

    /**
     * @return the name of the group in plural, never {@code null}
     */
    public String title()
    {
        return switch (this)
        {
            case BLOCKING -> IssuesMessages.Severity_Blocking;
            case CRITICAL -> IssuesMessages.Severity_Critical;
            case MAJOR -> IssuesMessages.Severity_Major;
            case OTHER -> IssuesMessages.Severity_Other;
        };
    }

    /**
     * @param list the status of a list, not {@code null}
     * @return whether a limit left out issues of this group
     */
    boolean isCutIn(LayerStatus list)
    {
        return Arrays.stream(SonarSeverity.values()).anyMatch(severity -> of(severity) == this && list.lacks(severity));
    }

    /**
     * @param counts the counts by severity, not {@code null}
     * @return the number of issues of this group
     */
    int in(SeverityCounts counts)
    {
        return switch (this)
        {
            case BLOCKING -> counts.blocker();
            case CRITICAL -> counts.critical();
            case MAJOR -> counts.major();
            case OTHER -> counts.minor() + counts.info();
        };
    }
}
