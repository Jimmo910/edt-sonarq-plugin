/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.osgi.util.NLS;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.net.Network;
import ru.jimmo.edt.sonarq.core.net.ProxyRoute;
import ru.jimmo.edt.sonarq.core.net.TestCertificates;
import ru.jimmo.edt.sonarq.core.net.TestProxy;
import ru.jimmo.edt.sonarq.core.net.TlsServer;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link CertificateCheck} and for {@link ConnectionCheck} with a proxy and a certificate file. */
public class CertificateCheckTest
{
    @Test
    public void theOwnerAndTheLastDayAreShown() throws Exception
    {
        String text = CertificateCheck.describe(TestCertificates.get().issuerFile().toString());
        assertTrue(text, text.contains(TestCertificates.ISSUER));
        assertFalse(text, text.contains("{"));
        assertTrue(text, text.startsWith(prefix(Messages.Settings_CertificateValid)));
    }

    @Test
    public void anExpiredOrUnusableFileIsNamed() throws Exception
    {
        String expired = CertificateCheck.describe(TestCertificates.get().expiredFile().toString());
        assertTrue(expired, expired.startsWith(prefix(Messages.Settings_CertificateExpired)));
        String missing = CertificateCheck.describe("/no/such/file.pem");
        assertTrue(missing, missing.startsWith(prefix(Messages.Settings_CertificateUnusable)));
    }

    private static String prefix(String message)
    {
        return message.substring(0, message.indexOf('{'));
    }

    /** The button uses the values of the page, so a file that is not saved yet as well. */
    @Test(timeout = 60_000)
    public void theConnectionIsTestedWithAFileThatIsNotSaved() throws Exception
    {
        AtomicReference<ProxyRoute> route = new AtomicReference<>();
        Network saved = new Network(_ -> route.get(), () -> "");
        try (TestProxy proxy = new TestProxy(); TlsServer server = new TlsServer(TestCertificates.GOOD))
        {
            proxy.host(TestCertificates.HOST, server.port());
            route.set(proxy.route());
            SonarConnection connection = SonarConnection.of("https://" + TestCertificates.HOST, "token", 10);
            ConnectionCheck.Outcome refused = ConnectionCheck.run(connection, saved, new NullProgressMonitor());
            assertFalse(refused.success());
            assertTrue(refused.text(), refused.text().contains(TestCertificates.ISSUER));
            assertTrue("the technical detail is in the tooltip",
                refused.details().lines().count() > refused.text().lines().count());
            ConnectionCheck.Outcome accepted = ConnectionCheck.run(connection,
                saved.withCertificateFile(TestCertificates.get().issuerFile().toString()), new NullProgressMonitor());
            assertEquals(NLS.bind(Messages.PreferencePage_TestSuccess, "10.4.1"), accepted.text());
            assertTrue(proxy.requests().get(0).startsWith("CONNECT"));
        }
    }
}
