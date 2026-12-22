/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.IOException;

import ru.jimmo.edt.sonarq.core.client.FailureKind;

/**
 * A connection that failed because of the proxy or of the certificate of the server. The message is technical and has
 * no credentials; the text for the user is chosen by {@link #kind()}.
 */
public final class ConnectionException extends IOException
{
    private static final long serialVersionUID = 1L;

    private final FailureKind kind;

    private final String subject;

    ConnectionException(FailureKind kind, String subject, String message, Throwable cause)
    {
        super(message, cause);
        this.kind = kind;
        this.subject = subject;
    }

    /**
     * Finds such a failure among the causes of another one.
     *
     * @param failure the failure, may be {@code null}
     * @return the first one, or {@code null}
     */
    public static ConnectionException in(Throwable failure)
    {
        return Failures.find(failure, ConnectionException.class);
    }

    /**
     * @return what is wrong, never {@code null}
     */
    public FailureKind kind()
    {
        return kind;
    }

    /**
     * @return the proxy, the issuer, the date or the names the text for the user mentions, never {@code null}
     */
    public String subject()
    {
        return subject;
    }
}
