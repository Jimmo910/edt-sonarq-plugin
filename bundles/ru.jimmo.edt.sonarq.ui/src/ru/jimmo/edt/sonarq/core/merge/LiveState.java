/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

/** The state of the live analysis of one text. */
public enum LiveState
{
    /** The text is not analysed live. */
    NOT_ANALYSED,
    /** The result is awaited. */
    PENDING,
    /** The text was analysed completely. */
    COMPLETE,
    /** The analysis failed, for example because the text does not parse. */
    FAILED,
    /** There is a result, but of an older text, engine or profile. */
    STALE
}
