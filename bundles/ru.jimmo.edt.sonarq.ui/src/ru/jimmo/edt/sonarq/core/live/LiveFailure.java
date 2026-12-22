/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

/**
 * Why the engine failed. The user-visible text is made by the caller from the reason.
 *
 * @param reason the kind of failure, not {@code null}
 * @param exitCode the exit code of the server process, or {@code null} when it is not known
 * @param detail technical text for a log: the last output of the server or the message of an exception, never
 *     {@code null}
 */
public record LiveFailure(Reason reason, Integer exitCode, String detail)
{
    /** The kinds of failure. */
    public enum Reason
    {
        /** The process could not be created: no such file, no permission. */
        LAUNCH_FAILED,

        /** The server did not become ready in time. */
        START_TIMEOUT,

        /** The server refused to initialize. */
        INITIALIZE_REJECTED,

        /** The server process ended by itself. */
        CRASHED,

        /** The server ran out of its heap limit. */
        OUT_OF_MEMORY,

        /** The server sent something that is not the protocol. */
        PROTOCOL_ERROR,

        /** The server did not answer an analysis request in time. */
        REQUEST_TIMEOUT
    }
}
