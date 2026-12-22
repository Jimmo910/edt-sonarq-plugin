/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/** Where the full list of issues comes from. */
enum ListSource
{
    /** The list of the server is not loaded: only live issues are known. */
    NONE,
    /** There is none, and no server either: the user has not checked the whole project. */
    UNCHECKED,
    /** The server analysed the project. */
    SERVER,
    /** The whole project was checked on this computer. */
    CHECK
}
