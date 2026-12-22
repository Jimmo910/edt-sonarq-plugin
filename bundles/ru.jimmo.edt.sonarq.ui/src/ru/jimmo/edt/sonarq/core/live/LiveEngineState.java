/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

/** The states of the live analysis engine. */
public enum LiveEngineState
{
    /** No server process. */
    STOPPED,

    /**
     * The server is being started, or waits for the next attempt after a crash. Requests are queued. A
     * {@link #READY} server comes back here when it begins to read the workspace later than expected.
     */
    STARTING,

    /** The server has read the workspace and answers requests. */
    READY,

    /** The server process is being ended. */
    STOPPING,

    /** The server cannot be started or keeps failing; only {@link LiveEngine#start()} tries again. */
    FAILED
}
