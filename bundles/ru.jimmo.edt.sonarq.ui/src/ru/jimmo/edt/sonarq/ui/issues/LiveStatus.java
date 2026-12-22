/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * The state of the live analysis of the changed modules.
 *
 * @param kind the state, not {@code null}
 * @param problem why it failed, one sentence for the user, or {@code null}
 */
public record LiveStatus(Kind kind, String problem)
{
    /** The states of the live analysis. */
    public enum Kind
    {
        /** Switched off or not available. */
        OFF,
        /** The engine reads the configuration. */
        PREPARING,
        /** Changed modules are analysed. */
        READY,
        /** The engine did not start or stopped working. */
        FAILED
    }

    /** The live analysis is switched off. */
    public static final LiveStatus OFF = new LiveStatus(Kind.OFF, null);

    /** The live analysis is starting. */
    public static final LiveStatus PREPARING = new LiveStatus(Kind.PREPARING, null);

    /** The live analysis works. */
    public static final LiveStatus READY = new LiveStatus(Kind.READY, null);

    /**
     * @param problem why it failed, one sentence for the user, or {@code null}
     * @return the failed state, never {@code null}
     */
    public static LiveStatus failed(String problem)
    {
        return new LiveStatus(Kind.FAILED, problem);
    }
}
