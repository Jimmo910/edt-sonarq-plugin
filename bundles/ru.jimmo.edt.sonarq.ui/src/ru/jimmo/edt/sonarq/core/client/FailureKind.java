/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

/** What went wrong with a SonarQube Web API call, in terms of what the user can do about it. */
public enum FailureKind
{
    /** The configured server URL is not a usable HTTP(S) address. */
    INVALID_URL,
    /** The configured server URL carries a user name or a password, which would leak with the address. */
    URL_WITH_CREDENTIALS,
    /** The token cannot be sent at all: it contains characters an HTTP header does not allow. */
    INVALID_TOKEN,
    /** The server host name cannot be resolved. */
    UNKNOWN_HOST,
    /** The host is known, but nothing accepts connections there. */
    CONNECTION_REFUSED,
    /** The server stayed silent for the configured timeout, or the whole call took too long. */
    TIMEOUT,
    /** No secure connection could be established, typically because of an untrusted certificate. */
    TLS,
    /** The connection broke while the request was running. */
    NETWORK,
    /** The calling thread was interrupted. */
    INTERRUPTED,
    /** The address redirects to another server, which did not receive the token. */
    REDIRECTED,
    /** HTTP 401. */
    UNAUTHORIZED,
    /** HTTP 403. */
    FORBIDDEN,
    /** HTTP 404. */
    NOT_FOUND,
    /** HTTP 429. */
    RATE_LIMITED,
    /** Any other HTTP 4xx. */
    REJECTED,
    /** HTTP 5xx. */
    SERVER_ERROR,
    /** The answer is not what a SonarQube server sends, e.g. an HTML login or proxy page. */
    NOT_SONARQUBE,
    /** Anything else; the exception message is the only description there is. */
    OTHER;

    /**
     * Maps an HTTP status code to a failure kind.
     *
     * @param statusCode the HTTP status code
     * @return the failure kind, {@link #OTHER} for a code that is not an HTTP error
     */
    static FailureKind ofStatus(int statusCode)
    {
        return switch (statusCode)
        {
            case 401 -> UNAUTHORIZED;
            case 403 -> FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 429 -> RATE_LIMITED;
            default ->
            {
                if (statusCode >= 500)
                {
                    yield SERVER_ERROR;
                }
                yield statusCode >= 400 ? REJECTED : OTHER;
            }
        };
    }
}
