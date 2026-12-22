/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/** The part of the project the list shows. */
public enum IssuesTab
{
    /** The module open in the editor. */
    OPEN_MODULE,
    /** The modules the user changed. */
    MY_CHANGES,
    /** All issues. */
    WHOLE_PROJECT
}
