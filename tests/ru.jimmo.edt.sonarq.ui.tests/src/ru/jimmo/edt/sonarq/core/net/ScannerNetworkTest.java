/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Map;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.analysis.ScannerCommandBuilder;
import ru.jimmo.edt.sonarq.core.analysis.ScannerLaunch;
import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;

/** Tests for {@link ScannerNetwork}. */
public class ScannerNetworkTest
{
    private static final ProxyRoute PROXY =
        new ProxyRoute(ProxyRoute.Type.HTTP, "proxy.example.com", 3128, "user", "pr0xy-s3cret");

    private Path folder;

    private Network before;

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("sonarq-scanner");
        before = Network.current();
    }

    @After
    public void tearDown()
    {
        Network.use(before);
        TempDirectories.delete(folder);
    }

    private Map<String, String> variables(Map<String, String> inherited, String arguments) throws IOException
    {
        return new ScannerNetwork(inherited, arguments).variables(PROXY,
            TestCertificates.get().issuerFile().toString(), folder);
    }

    @Test
    public void theScannerGetsTheProxyAndTheCertificates() throws Exception
    {
        Map<String, String> variables = variables(Map.of("SONAR_USER_HOME", folder.toString()), "");
        assertEquals("proxy.example.com", variables.get("SONAR_SCANNER_PROXY_HOST"));
        assertEquals("3128", variables.get("SONAR_SCANNER_PROXY_PORT"));
        assertEquals("user", variables.get("SONAR_SCANNER_PROXY_USER"));
        assertEquals("pr0xy-s3cret", variables.get("SONAR_SCANNER_PROXY_PASSWORD"));
        KeyStore store = KeyStore.getInstance(Path.of(variables.get("SONAR_SCANNER_TRUSTSTORE_PATH")).toFile(),
            variables.get("SONAR_SCANNER_TRUSTSTORE_PASSWORD").toCharArray());
        assertEquals(1, store.size());
    }

    /** Otherwise the password could go to another proxy than the one it belongs to. */
    @Test
    public void whatTheUserHasSetForTheScannerWins() throws IOException
    {
        assertEquals(Map.of(), variables(Map.of("SONAR_SCANNER_PROXY_HOST", "mine", "SONAR_SCANNER_TRUSTSTORE_PATH",
            "mine"), ""));
        assertEquals(Map.of(), variables(Map.of(),
            "-Dsonar.scanner.proxyHost=mine -Dsonar.scanner.truststorePath=mine"));
        Files.createDirectories(folder.resolve("ssl"));
        Files.createFile(folder.resolve("ssl").resolve("truststore.p12"));
        assertFalse(variables(Map.of("SONAR_USER_HOME", folder.toString()), "")
            .containsKey("SONAR_SCANNER_TRUSTSTORE_PATH"));
    }

    @Test
    public void thePasswordIsNotOnTheCommandLine()
    {
        Network.use(new Network(_ -> PROXY, () -> "", Set::of));
        ScannerLaunch launch = ScannerCommandBuilder.build(Path.of("sonar-scanner"),
            SonarConnection.of("https://sonar.example.com", "token", 30), "key", "main", folder, "src",
            folder.resolve("work"), null);
        assertEquals("pr0xy-s3cret", launch.environment().get("SONAR_SCANNER_PROXY_PASSWORD"));
        assertTrue(launch.command().stream().noneMatch(argument -> argument.contains("pr0xy-s3cret")));
    }
}
