/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

/** What is known about the place of a merged issue in the current text. */
public enum IssuePlace
{
    /** The line is verified against the current text. */
    LINE,
    /** The line is the one the server reported; it is not verified, because a text is not read (yet). */
    REPORTED,
    /** The issue is about the whole file. */
    FILE,
    /** The issue is about the whole project. */
    PROJECT,
    /** The issue is in a file outside the workspace project. */
    OUTSIDE,
    /** The issue belongs to the file, but its line could not be determined. No marker, no suppression. */
    UNKNOWN
}
