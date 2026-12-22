/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.net.Network;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;

/** Checks server settings for the "Test Connection" button; free of SWT, so it can be tested headless. */
final class ConnectionCheck
{
    private ConnectionCheck()
    {
    }

    /**
     * The outcome of a check.
     *
     * @param success whether issues can be loaded with these settings
     * @param text the localized one-line result, not {@code null}
     * @param details the result with the technical detail, not {@code null}
     */
    record Outcome(boolean success, String text, String details)
    {
    }

    /**
     * Checks that a SonarQube server answers at the URL and accepts the token.
     *
     * <p>The version alone proves nothing about the token: {@code /api/server/version} is public and answers
     * 200 to any credentials.
     *
     * @param connection the settings to check, not {@code null}
     * @param network the proxy and the certificates, also ones that are not saved yet, not {@code null}
     * @param monitor the monitor that aborts the check, not {@code null}
     * @return the outcome, never {@code null}; every failure is reported through it, none is thrown
     */
    static Outcome run(SonarConnection connection, Network network, IProgressMonitor monitor)
    {
        // A one-shot probe of settings the user has not saved yet, so it gets a client of its own (rather
        // than the shared one, which would be keyed to a half-typed URL) and closes it here instead of
        // leaving its selector thread to the garbage collector.
        try (SonarHttpClient client = new SonarHttpClient(connection, network))
        {
            return RequestCancellation.callWith(monitor, () -> check(client, connection.token().isEmpty()));
        }
        catch (SonarServerException e)
        {
            return failure(ServerFailureMessages.headline(e), ServerFailureMessages.describe(e));
        }
        catch (RuntimeException e)
        {
            Platform.getLog(ConnectionCheck.class).error(e.toString(), e);
            return failure(Messages.PreferencePage_TestUnexpected,
                Messages.PreferencePage_TestUnexpected + System.lineSeparator() + e);
        }
    }

    private static Outcome check(SonarHttpClient client, boolean anonymous) throws SonarServerException
    {
        String version = client.serverVersion();
        boolean accepted = client.validateToken();
        if (!accepted)
        {
            String reason = anonymous ? Messages.PreferencePage_TestTokenMissing : Messages.ServerFailure_InvalidToken;
            return failure(reason, reason);
        }
        String text = NLS.bind(
            anonymous ? Messages.PreferencePage_TestAnonymous : Messages.PreferencePage_TestSuccess, version);
        return new Outcome(true, text, text);
    }

    private static Outcome failure(String text, String details)
    {
        return new Outcome(false, NLS.bind(Messages.PreferencePage_TestFailure, text),
            NLS.bind(Messages.PreferencePage_TestFailure, details));
    }
}
