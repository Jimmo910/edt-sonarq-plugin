/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.analysis.ScannerCommandBuilder;
import ru.jimmo.edt.sonarq.core.analysis.ScannerLaunch;
import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link ScannerNetwork}. */
public class ScannerNetworkTest
{
    private static final ProxyRoute PROXY =
        new ProxyRoute(ProxyRoute.Type.HTTP, "proxy.example.com", 3128, "user", "pr0xy-s3cret");

    private final List<Path> stores = new ArrayList<>();

    private Path folder;

    private Network before;

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("sonarq-scanner");
        before = Network.current();
    }

    @After
    public void tearDown() throws IOException
    {
        for (Path store : stores)
        {
            Files.deleteIfExists(store);
        }
        Network.use(before);
        TempDirectories.delete(folder);
    }

    private Map<String, String> variables(Map<String, String> inherited, String arguments) throws IOException
    {
        ScannerEnvironment environment = new ScannerNetwork(inherited, arguments).environment(PROXY,
            TestCertificates.get().issuerFile().toString());
        if (environment.trustStore() != null)
        {
            stores.add(environment.trustStore());
        }
        return environment.variables();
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

    /** Projects are analysed at the same time, and one run must not take the file of another one away. */
    @Test
    public void everyRunHasItsOwnStoreUntilItEnds() throws Exception
    {
        String certificates = TestCertificates.get().issuerFile().toString();
        Network.use(new Network(_ -> ProxyRoute.DIRECT, () -> certificates, Set::of));
        Path workDir = folder.resolve("work");
        try (ScannerLaunch first = launch(workDir))
        {
            assertEquals(first.trustStore().toString(), first.environment().get("SONAR_SCANNER_TRUSTSTORE_PATH"));
            assertFalse("the scanner empties its folder", first.trustStore().startsWith(folder));
            if (Files.getFileAttributeView(first.trustStore(), PosixFileAttributeView.class) != null)
            {
                assertEquals("rw-------",
                    PosixFilePermissions.toString(Files.getPosixFilePermissions(first.trustStore())));
            }
            ScannerLaunch second = launch(workDir);
            assertNotEquals(first.trustStore(), second.trustStore());
            second.close();
            assertFalse(Files.exists(second.trustStore()));
            assertTrue("the first run goes on", Files.exists(first.trustStore()));
        }
    }

    private ScannerLaunch launch(Path workDir) throws IOException
    {
        return ScannerCommandBuilder.build(Path.of("sonar-scanner"),
            SonarConnection.of("https://sonar.example.com", "squ_t0ken", 30), "key", "main", folder, "src", workDir,
            null);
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

    /** The scanner would connect past the proxy. */
    @Test
    public void withoutUsableProxySettingsTheScannerIsNotStarted()
    {
        Network.use(new Network(_ ->
        {
            throw new IllegalStateException("pr0xy-s3cret");
        }, () -> "", Set::of));
        assertNotLaunched(Messages.ServerFailure_ProxySettings);
        Network.use(new Network(_ -> new ProxyRoute(ProxyRoute.Type.HTTP, "user:pr0xy-s3cret@proxy.example.com", 3128,
            "", ""), () -> "", Set::of));
        assertNotLaunched(Messages.ServerFailure_ProxyAddress);
    }

    private void assertNotLaunched(String reason)
    {
        String text = assertThrows(IOException.class, () -> launch(folder.resolve("work"))).getMessage();
        assertTrue(text, text.startsWith(reason));
        assertFalse(text, text.contains("pr0xy-s3cret"));
    }

    @Test
    public void thePasswordIsNotOnTheCommandLine() throws IOException
    {
        Network.use(new Network(_ -> PROXY, () -> "", Set::of));
        ScannerLaunch launch = launch(folder.resolve("work"));
        assertEquals("pr0xy-s3cret", launch.environment().get("SONAR_SCANNER_PROXY_PASSWORD"));
        assertTrue(launch.command().stream().noneMatch(argument -> argument.contains("pr0xy-s3cret")));
    }

    @Test
    public void theTextHasOnlyTheNamesOfTheVariables() throws IOException
    {
        Network.use(new Network(_ -> PROXY, () -> "", Set::of));
        String launch = launch(folder.resolve("work")).toString();
        String environment = new ScannerNetwork(Map.of(), "").environment(PROXY, "").toString();
        assertTrue(launch, launch.contains("SONAR_TOKEN"));
        for (String text : new String[] { launch, environment })
        {
            assertTrue(text, text.contains("SONAR_SCANNER_PROXY_PASSWORD"));
            assertFalse(text, text.contains("pr0xy-s3cret"));
            assertFalse(text, text.contains("squ_t0ken"));
        }
    }
}
