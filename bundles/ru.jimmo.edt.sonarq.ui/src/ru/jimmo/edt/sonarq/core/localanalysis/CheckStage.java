/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import java.util.Objects;

/**
 * What a check of the whole project does, once its engine told about the files.
 *
 * @param kind the stage, not {@code null}
 * @param minutes the rounded remaining time while the files are analysed: {@code 0} for less than a minute,
 *     {@link #OVER_AN_HOUR}, or {@link #UNKNOWN} when it cannot be told
 */
public record CheckStage(Kind kind, int minutes)
{
    /** The stages. */
    public enum Kind
    {
        /** The files are analysed. */
        ANALYZING,
        /** Only a few files are left, but they may take long. */
        LAST_FILES,
        /** All files are analysed, the report is written and read. */
        LISTING
    }

    /** Instead of a time that cannot be told. */
    public static final int UNKNOWN = -1;

    /** Instead of a time nobody can foretell well. */
    public static final int OVER_AN_HOUR = 61;

    /** The last files are analysed. */
    public static final CheckStage LAST_FILES = new CheckStage(Kind.LAST_FILES, UNKNOWN);

    /** The report is written and read. */
    public static final CheckStage LISTING = new CheckStage(Kind.LISTING, UNKNOWN);

    /** Requires the kind. */
    public CheckStage
    {
        Objects.requireNonNull(kind);
    }

    /**
     * @param minutes the remaining time as in {@link #minutes()}
     * @return the stage of the analysis, never {@code null}
     */
    public static CheckStage analyzing(int minutes)
    {
        return new CheckStage(Kind.ANALYZING, minutes);
    }
}
