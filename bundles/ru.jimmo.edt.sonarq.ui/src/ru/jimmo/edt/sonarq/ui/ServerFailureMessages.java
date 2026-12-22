/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui;

import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;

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
        String status = String.valueOf(e.getStatusCode());
        return switch (e.getKind())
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
            case REDIRECTED -> NLS.bind(Messages.ServerFailure_Redirected, e.getRedirectTarget());
            case UNAUTHORIZED -> NLS.bind(Messages.IssuesView_Status_AuthError, status);
            case FORBIDDEN -> NLS.bind(Messages.ServerFailure_Forbidden, status);
            case NOT_FOUND -> NLS.bind(Messages.ServerFailure_NotFound, status);
            case RATE_LIMITED -> NLS.bind(Messages.ServerFailure_RateLimited, status);
            case REJECTED -> NLS.bind(Messages.ServerFailure_Rejected, status);
            case SERVER_ERROR -> NLS.bind(Messages.ServerFailure_ServerError, status);
            case NOT_SONARQUBE -> Messages.ServerFailure_NotSonarQube;
            case OTHER -> e.getMessage();
        };
    }

    /**
     * Returns the explanation of a failure of which only the kind is known.
     *
     * @param kind the kind, not {@code null}
     * @return the explanation, never {@code null}
     */
    public static String headline(FailureKind kind)
    {
        String text = switch (kind)
        {
            case REDIRECTED -> Messages.ServerFailure_RedirectedElsewhere;
            case OTHER -> Messages.ServerFailure_Other;
            default -> headline(new SonarServerException(kind, "", null)); //$NON-NLS-1$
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
