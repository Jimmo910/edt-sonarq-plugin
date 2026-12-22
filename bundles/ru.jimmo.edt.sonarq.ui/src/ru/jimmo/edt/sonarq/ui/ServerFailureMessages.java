/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui;

import java.io.IOException;

import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.net.ConnectionException;

/** Turns a failed server call into text that tells the user what to do about it. */
public final class ServerFailureMessages
{
    private ServerFailureMessages()
    {
    }

    /**
     * Returns the one-line localized explanation of a failure.
     *
     * @param e the failure, not {@code null}
     * @return the explanation; the exception's own message for {@link FailureKind#OTHER}, never {@code null}
     */
    public static String headline(SonarServerException e)
    {
        return headline(e.getKind(), e.getSubject(), String.valueOf(e.getStatusCode()), e.getMessage());
    }

    private static String headline(FailureKind kind, String subject, String status, String message)
    {
        return switch (kind)
        {
            case INVALID_URL -> Messages.ServerFailure_InvalidUrl;
            case URL_WITH_CREDENTIALS -> Messages.ServerFailure_UrlWithCredentials;
            case INVALID_TOKEN -> Messages.ServerFailure_InvalidToken;
            case UNKNOWN_HOST -> Messages.ServerFailure_UnknownHost;
            case CONNECTION_REFUSED -> Messages.ServerFailure_ConnectionRefused;
            case TIMEOUT -> Messages.ServerFailure_Timeout;
            case TLS -> Messages.ServerFailure_Tls;
            case NETWORK -> Messages.ServerFailure_Network;
            case INTERRUPTED -> Messages.ServerFailure_Interrupted;
            case REDIRECTED -> NLS.bind(Messages.ServerFailure_Redirected, subject);
            case UNAUTHORIZED -> NLS.bind(Messages.IssuesView_Status_AuthError, status);
            case FORBIDDEN -> NLS.bind(Messages.ServerFailure_Forbidden, status);
            case NOT_FOUND -> NLS.bind(Messages.ServerFailure_NotFound, status);
            case BRANCH_NOT_FOUND -> Messages.ServerFailure_BranchNotFound;
            case NOT_ANALYSED -> Messages.ServerFailure_NotAnalysed;
            case ANALYSES_REFUSED -> Messages.ServerFailure_AnalysesRefused;
            case RATE_LIMITED -> NLS.bind(Messages.ServerFailure_RateLimited, status);
            case REJECTED -> NLS.bind(Messages.ServerFailure_Rejected, status);
            case SERVER_ERROR -> NLS.bind(Messages.ServerFailure_ServerError, status);
            case NOT_SONARQUBE -> Messages.ServerFailure_NotSonarQube;
            case PROXY_UNREACHABLE -> bind(Messages.ServerFailure_ProxyUnreachable, " %s", subject); //$NON-NLS-1$
            case PROXY_AUTHENTICATION -> bind(Messages.ServerFailure_ProxyAuthentication, " %s", subject); //$NON-NLS-1$
            case PROXY_PASSWORD_BLOCKED ->
                bind(Messages.ServerFailure_ProxyPasswordBlocked, " %s", subject); //$NON-NLS-1$
            case PROXY_SCHEME -> bind(Messages.ServerFailure_ProxyScheme, " %s", subject); //$NON-NLS-1$
            case PROXY_REFUSED -> bind(Messages.ServerFailure_ProxyRefused, " %s", subject); //$NON-NLS-1$
            case PROXY_SOCKS -> bind(Messages.ServerFailure_ProxySocks, " %s", subject); //$NON-NLS-1$
            case PROXY_ADDRESS -> Messages.ServerFailure_ProxyAddress;
            case PROXY_SETTINGS -> Messages.ServerFailure_ProxySettings;
            case CERTIFICATE_ISSUER -> bind(Messages.ServerFailure_CertificateIssuer, " \"%s\"", subject); //$NON-NLS-1$
            case CERTIFICATE_EXPIRED -> bind(Messages.ServerFailure_CertificateExpired, " (%s)", subject); //$NON-NLS-1$
            case CERTIFICATE_NOT_YET_VALID ->
                bind(Messages.ServerFailure_CertificateNotYetValid, " (%s)", subject); //$NON-NLS-1$
            case CERTIFICATE_HOST -> bind(Messages.ServerFailure_CertificateHost, " (%s)", subject); //$NON-NLS-1$
            case CERTIFICATE_FILE -> bind(Messages.ServerFailure_CertificateFile, " %s", subject); //$NON-NLS-1$
            case OTHER -> message;
        };
    }

    /** Leaves no gap in the text when the subject is not known. */
    private static String bind(String text, String format, String subject)
    {
        return NLS.bind(text, subject.isEmpty() ? "" : String.format(format, subject)); //$NON-NLS-1$
    }

    /**
     * Turns a failure of the proxy or the certificate into one whose message the user understands. For the parts of the
     * plug-in that show the message of an exception as it is.
     *
     * @param e the failure, not {@code null}
     * @return the failure with the explanation and, on the next line, the technical detail, never {@code null}
     */
    public static IOException inWords(ConnectionException e)
    {
        return new IOException(headline(e.kind(), e.subject(), "", e.getMessage()) //$NON-NLS-1$
            + System.lineSeparator() + e.getMessage(), e);
    }

    /**
     * Returns the explanation of a failure of which only the kind and the subject are known.
     *
     * @param kind the kind, not {@code null}
     * @param subject the proxy, the issuer or something else the text names, empty when it is not known, not
     *     {@code null}
     * @return the explanation, never {@code null}
     */
    public static String headline(FailureKind kind, String subject)
    {
        String text = switch (kind)
        {
            case REDIRECTED -> Messages.ServerFailure_RedirectedElsewhere;
            case OTHER -> Messages.ServerFailure_Other;
            default -> headline(SonarServerException.about(kind, subject, "", null)); //$NON-NLS-1$
        };
        // The status code is not known.
        return text.replaceFirst(" \\(HTTP \\d+\\)", ""); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /**
     * Returns the explanation followed, on the next line, by the technical detail. A status line shows only
     * the first line; tooltips and the details dialog show both.
     *
     * @param e the failure, not {@code null}
     * @return the full message, never {@code null}
     */
    public static String describe(SonarServerException e)
    {
        if (e.getKind() == FailureKind.OTHER)
        {
            return e.getMessage();
        }
        return headline(e) + System.lineSeparator() + e.getMessage();
    }
}
