/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.provider;

/** Signals that the server's answers do not tell where an analysis would land, so it must not be started. */
public class AnalysisTargetException extends Exception
{
    private static final long serialVersionUID = 1L;

    /** What could not be established. */
    public enum Reason
    {
        /** The server did not name its edition, or named an unknown one. */
        EDITION_UNKNOWN,

        /** The server supports branches but did not report the main branch of the project. */
        MAIN_BRANCH_UNKNOWN,

        /** The scanner would replace a <code>${...}</code> in the branch name or the project key. */
        EXPANDABLE_NAME
    }

    private final Reason reason;

    /**
     * Creates the exception.
     *
     * @param reason what could not be established, not {@code null}
     */
    public AnalysisTargetException(Reason reason)
    {
        super(reason.name());
        this.reason = reason;
    }

    /**
     * Returns what could not be established.
     *
     * @return the reason, never {@code null}
     */
    public Reason reason()
    {
        return reason;
    }
}
