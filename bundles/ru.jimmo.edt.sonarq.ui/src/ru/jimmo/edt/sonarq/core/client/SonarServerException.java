/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

/**
 * Signals a failed SonarQube Web API call.
 *
 * <p>{@link #getMessage()} is a technical description and is never blank; {@link #getKind()} is what a
 * localized message for the user is chosen by.
 */
public class SonarServerException extends Exception
{
    private static final long serialVersionUID = 2L;

    private final FailureKind kind;

    private final int statusCode;

    private final String subject;

    /**
     * Creates an exception for an HTTP error response.
     *
     * @param statusCode the HTTP status code
     * @param message the error message; a blank one is replaced by the status code
     */
    public SonarServerException(int statusCode, String message)
    {
        this(FailureKind.ofStatus(statusCode), statusCode, message, null, ""); //$NON-NLS-1$
    }

    /**
     * Creates an exception for a failure that has no more specific kind than {@link FailureKind#OTHER}.
     *
     * @param message the error message; a blank one is replaced by a description of the cause
     * @param cause the underlying failure, not {@code null}
     */
    public SonarServerException(String message, Throwable cause)
    {
        this(FailureKind.OTHER, 0, message, cause, ""); //$NON-NLS-1$
    }

    /**
     * Creates an exception of a known kind that is not an HTTP error status.
     *
     * @param kind the failure kind, not {@code null}
     * @param message the error message; a blank one is replaced by a description of the cause or the kind
     * @param cause the underlying failure, may be {@code null}
     */
    public SonarServerException(FailureKind kind, String message, Throwable cause)
    {
        this(kind, 0, message, cause, ""); //$NON-NLS-1$
    }

    private SonarServerException(FailureKind kind, int statusCode, String message, Throwable cause,
        String subject)
    {
        super(describe(kind, statusCode, message, cause), cause);
        this.kind = kind;
        this.statusCode = statusCode;
        this.subject = subject;
    }

    /**
     * Creates an exception for a call that a redirect took to another server without the token.
     *
     * @param statusCode the HTTP status code of the final answer
     * @param redirectTarget the base URL the configured address redirects to, not {@code null}
     * @param message the error message, not {@code null}
     * @return the exception, never {@code null}
     */
    static SonarServerException redirected(int statusCode, String redirectTarget, String message)
    {
        return new SonarServerException(FailureKind.REDIRECTED, statusCode, message, null, redirectTarget);
    }

    /**
     * Creates an exception for a connection that failed because of the proxy or of the certificate.
     *
     * @param kind the failure kind, not {@code null}
     * @param subject what the text for the user names, see {@link #getSubject()}, not {@code null}
     * @param message the error message, not {@code null}
     * @param cause the underlying failure, may be {@code null}
     * @return the exception, never {@code null}
     */
    public static SonarServerException about(FailureKind kind, String subject, String message, Throwable cause)
    {
        return new SonarServerException(kind, 0, message, cause, subject);
    }

    /**
     * Returns the failure kind.
     *
     * @return the kind, never {@code null}
     */
    public FailureKind getKind()
    {
        return kind;
    }

    /**
     * Returns the HTTP status code.
     *
     * @return the status code, {@code 0} for transport failures
     */
    public int getStatusCode()
    {
        return statusCode;
    }

    /**
     * Returns what the text for the user names besides the kind: the base URL a redirect leads to, the proxy, or the
     * issuer, the date or the hosts of a certificate.
     *
     * @return the name, empty when there is none, never {@code null}
     */
    public String getSubject()
    {
        return subject;
    }

    /** The JDK reports, for example, an unresolvable host by an exception with no message at all. */
    private static String describe(FailureKind kind, int statusCode, String message, Throwable cause)
    {
        if (message != null && !message.isBlank())
        {
            return message;
        }
        if (cause != null)
        {
            return cause.toString();
        }
        return statusCode > 0 ? "HTTP " + statusCode : kind.name(); //$NON-NLS-1$
    }
}
