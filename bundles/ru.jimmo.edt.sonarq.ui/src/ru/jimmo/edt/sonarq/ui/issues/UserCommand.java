/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/** What a button or a link of a page or a banner does. */
public enum UserCommand
{
    /** Opens the setup of the server. */
    CONNECT,
    /** Switches to the live analysis without a server. */
    WORK_WITHOUT_SERVER,
    /** Accepts the proposed server project. */
    CONFIRM_PROJECT,
    /** Opens the choice of the server project. */
    CHOOSE_SERVER_PROJECT,
    /** Loads the issues. */
    REFRESH,
    /** Stops loading. */
    CANCEL,
    /** Opens the settings. */
    SETTINGS,
    /** Asks the server again. */
    RETRY_SERVER,
    /** Starts the live analysis again. */
    RETRY_LIVE,
    /** Switches the live analysis on. */
    ENABLE_LIVE,
    /** Checks the whole project without a server. */
    CHECK_PROJECT,
    /** Shows what the server answered. */
    SERVER_DETAILS,
    /** Shows why the live analysis failed. */
    LIVE_DETAILS,
    /** Opens the tab of the whole project. */
    SHOW_WHOLE_PROJECT,
    /** Clears the search and switches all severities on. */
    CLEAR_FILTER,
    /** Hides the message of the host. */
    HIDE_NOTICE
}
