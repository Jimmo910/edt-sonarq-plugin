/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.osgi.util.NLS;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.core.net.Network;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link ConnectionCheck}. */
public class ConnectionCheckTest
{
    private StubSonarServer server;

    @Before
    public void setUp() throws IOException
    {
        server = new StubSonarServer();
    }

    @After
    public void tearDown()
    {
        server.close();
    }

    private void serve(String version, boolean valid)
    {
        server.respond("/api/server/version", 200, version);
        server.respond("/api/authentication/validate", 200, "{\"valid\":" + valid + "}");
    }

    private static ConnectionCheck.Outcome check(String url, String token, int timeoutSeconds)
    {
        return ConnectionCheck.run(SonarConnection.of(url, token, timeoutSeconds), Network.direct(),
            new NullProgressMonitor());
    }

    private static void assertFailed(String reason, ConnectionCheck.Outcome outcome)
    {
        assertFalse(outcome.success());
        assertEquals(NLS.bind(Messages.PreferencePage_TestFailure, reason), outcome.text());
        assertTrue(outcome.details().startsWith(outcome.text()));
    }

    @Test
    public void aValidTokenIsReportedWithTheVersion()
    {
        serve("10.4.1.88267", true);
        ConnectionCheck.Outcome outcome = check(server.url(), "token", 10);
        assertTrue(outcome.success());
        assertEquals(NLS.bind(Messages.PreferencePage_TestSuccess, "10.4.1.88267"), outcome.text());
    }

    /** The version endpoint is public, so checking it alone used to pass any token. */
    @Test
    public void aWrongTokenIsReportedAlthoughTheVersionIsAvailable()
    {
        serve("10.4.1", false);
        assertFailed(Messages.ServerFailure_InvalidToken, check(server.url(), "wrong", 10));
    }

    @Test
    public void anEmptyTokenIsNamedWhenAnonymousAccessIsAllowed()
    {
        serve("10.4.1", true);
        ConnectionCheck.Outcome outcome = check(server.url(), "", 10);
        assertTrue(outcome.success());
        assertEquals(NLS.bind(Messages.PreferencePage_TestAnonymous, "10.4.1"), outcome.text());
    }

    @Test
    public void anEmptyTokenIsNamedWhenTheServerRequiresOne()
    {
        serve("10.4.1", false);
        assertFailed(Messages.PreferencePage_TestTokenMissing, check(server.url(), "", 10));
    }

    @Test
    public void aPageInsteadOfAVersionIsReported()
    {
        serve("<html>Welcome</html>", true);
        assertFailed(Messages.ServerFailure_NotSonarQube, check(server.url(), "token", 10));
    }

    /** An invalid URL used to leave the page at "Loading..." forever. */
    @Test
    public void anInvalidUrlIsReported()
    {
        assertFailed(Messages.ServerFailure_InvalidUrl, check("not a url", "token", 10));
        assertFailed(Messages.ServerFailure_InvalidUrl, check("", "token", 10));
    }

    /** A zero timeout is rejected by the JDK client builder with an unchecked exception. */
    @Test
    public void anUnexpectedFailureIsReported()
    {
        assertFailed(Messages.PreferencePage_TestUnexpected, check(server.url(), "token", 0));
    }

    @Test
    public void aUrlWithCredentialsIsRefusedWithoutQuotingThem()
    {
        ConnectionCheck.Outcome outcome = check("http://user:s3cret@127.0.0.1", "token", 10);
        assertFailed(Messages.ServerFailure_UrlWithCredentials, outcome);
        assertFalse(outcome.details().contains("s3cret"));
    }
}
