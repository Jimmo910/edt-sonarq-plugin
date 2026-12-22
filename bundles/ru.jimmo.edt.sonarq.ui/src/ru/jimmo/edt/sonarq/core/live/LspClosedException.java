/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.io.IOException;

/** Completes the requests that were waiting for an answer when the connection ended. */
final class LspClosedException extends IOException
{
    private static final long serialVersionUID = 1L;

    /** Why a connection ended. */
    enum Reason
    {
        /** This side closed the connection. */
        CLOSED,

        /** The server closed its output, normally because its process ended. */
        END_OF_STREAM,

        /** The server sent something that is not the protocol, or a message over the size limit. */
        PROTOCOL_ERROR
    }

    private final Reason reason;

    LspClosedException(Reason reason, String message)
    {
        super(message);
        this.reason = reason;
    }

    Reason reason()
    {
        return reason;
    }
}
