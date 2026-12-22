/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

/** How much of the server's list a refresh got, from the best to the worst. */
public enum Completeness
{
    /** Every issue. */
    COMPLETE,
    /** As many issues as the server gives out for one query. */
    TRUNCATED,
    /** Some pages failed, or the project was analysed again while the pages were read. */
    PARTIAL
}
