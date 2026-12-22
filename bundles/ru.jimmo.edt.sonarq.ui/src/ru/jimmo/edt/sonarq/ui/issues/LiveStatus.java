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
 * @param note a text for the user, or {@code null}: why it failed or does not run, what is being prepared, or why a
 *     working analysis says less than usual, for example because there are too many changed modules
 * @param causedBySettings whether it failed because of something the user has to change in the settings
 */
public record LiveStatus(Kind kind, String note, boolean causedBySettings)
{
    /** The states of the live analysis. */
    public enum Kind
    {
        /** The user switched it off in the settings. */
        DISABLED,
        /** Does not run now for another reason. */
        OFF,
        /** The engine reads the configuration. */
        PREPARING,
        /** Changed modules are analysed. */
        READY,
        /** The engine did not start or stopped working. */
        FAILED
    }

    /**
     * A state the settings are not to blame for.
     *
     * @param kind the state, not {@code null}
     * @param note a text for the user, or {@code null}
     */
    public LiveStatus(Kind kind, String note)
    {
        this(kind, note, false);
    }

    /** The live analysis is switched off in the settings. */
    public static final LiveStatus DISABLED = new LiveStatus(Kind.DISABLED, null);

    /** The live analysis does not run. */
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
