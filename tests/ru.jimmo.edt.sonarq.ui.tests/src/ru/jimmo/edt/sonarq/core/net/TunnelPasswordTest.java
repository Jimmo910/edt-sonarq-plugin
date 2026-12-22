/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;
import org.junit.Assume;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.net.child.TunnelPasswordClient;

/**
 * Proves the advice the user gets when Java keeps the password of the proxy back. Java reads the setting only once, so
 * the connections are made in a new process.
 */
public class TunnelPasswordTest
{
    private static void addLocation(Class<?> type, Set<String> classPath) throws URISyntaxException
    {
        Path location = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        classPath.add(location.toString());
        // A bundle that is started from its project.
        Path classes = location.resolve("target").resolve("classes");
        if (Files.isDirectory(classes))
        {
            classPath.add(classes.toString());
        }
    }

    @Test(timeout = 120_000)
    public void theAdvisedSettingLetsThePasswordThrough() throws Exception
    {
        Assume.assumeTrue("starts a process", System.getProperty("os.name").startsWith("Linux"));
        Set<String> classPath = new LinkedHashSet<>();
        addLocation(Network.class, classPath);
        addLocation(TunnelPasswordClient.class, classPath);
        addLocation(Platform.class, classPath);
        addLocation(IStatus.class, classPath);
        try (TestProxy proxy = new TestProxy(); TlsServer server = new TlsServer(TestCertificates.GOOD))
        {
            proxy.protect("user", "password").host(TestCertificates.HOST, server.port());
            Process process = new ProcessBuilder(
                List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-D" + Failures.TUNNEL_SCHEMES + "=", "-cp", String.join(File.pathSeparator, classPath),
                    TunnelPasswordClient.class.getName(), String.valueOf(proxy.port()),
                    TestCertificates.get().issuerFile().toString(), "https://" + TestCertificates.HOST + "/"))
                .redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(process.waitFor(30, TimeUnit.SECONDS));
            assertEquals(output, 0, process.exitValue());
            assertEquals("200 hello", output.strip());
            server.requests().forEach(headers -> assertTrue(!headers.containsKey("Proxy-Authorization")));
        }
    }
}
