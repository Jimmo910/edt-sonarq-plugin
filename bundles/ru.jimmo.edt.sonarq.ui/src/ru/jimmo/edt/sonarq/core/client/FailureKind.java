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
    /** No secure connection could be established, for a reason other than the certificate kinds below. */
    TLS,
    /** The proxy cannot be found, refuses connections or does not answer. */
    PROXY_UNREACHABLE,
    /** The proxy wants a user name and a password (HTTP 407), or does not accept the ones of the settings. */
    PROXY_AUTHENTICATION,
    /** The proxy wants the password, but Java is not allowed to send it for an https address. */
    PROXY_PASSWORD_BLOCKED,
    /** The proxy offers only ways to log in that the client does not know, for example NTLM. */
    PROXY_SCHEME,
    /** The proxy answers, but does not connect to the server. */
    PROXY_REFUSED,
    /** The settings name a SOCKS proxy, which the client cannot use. */
    PROXY_SOCKS,
    /** The proxy host of the settings carries a user name or a password, which would leak with the address. */
    PROXY_ADDRESS,
    /** The proxy settings cannot be read, so it is not known whether a direct connection is allowed. */
    PROXY_SETTINGS,
    /** The certificate of the server comes from an issuer nobody here trusts. */
    CERTIFICATE_ISSUER,
    /** The certificate of the server has expired. */
    CERTIFICATE_EXPIRED,
    /** The certificate of the server is not valid yet, or the clock of this computer is wrong. */
    CERTIFICATE_NOT_YET_VALID,
    /** The certificate is for other host names than the one in the address. */
    CERTIFICATE_HOST,
    /** The issuer is not trusted, and the certificate file of the settings cannot be read. */
    CERTIFICATE_FILE,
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
    /** The project is on the server, but the branch that was asked for is not any more. */
    BRANCH_NOT_FOUND,
    /** The project is on the server, but was never analysed. */
    NOT_ANALYSED,
    /** The project is on the server and shows no issues, but the server refuses to tell whether it was analysed. */
    ANALYSES_REFUSED,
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
