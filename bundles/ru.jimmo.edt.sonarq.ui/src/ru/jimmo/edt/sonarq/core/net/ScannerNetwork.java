/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.LinkedHashMap;
import java.util.Map;

import org.eclipse.core.runtime.Platform;

/**
 * Passes the proxy and the additional certificates on to SonarScanner CLI in environment variables, because the command
 * line of a process can be read by others. The scanner reads the certificates of the operating system itself.
 */
final class ScannerNetwork
{
    private static final String PROXY = "SONAR_SCANNER_PROXY_"; //$NON-NLS-1$

    private static final String TRUST_STORE = "SONAR_SCANNER_TRUSTSTORE_"; //$NON-NLS-1$

    /** The store has public certificates only, so this is no secret; the scanner wants a password. */
    private static final String STORE_PASSWORD = "changeit"; //$NON-NLS-1$

    private final Map<String, String> inherited;

    private final String arguments;

    ScannerNetwork(Map<String, String> inherited, String arguments)
    {
        this.inherited = inherited;
        this.arguments = arguments;
    }

    ScannerEnvironment environment(ProxyRoute route, String certificateFile)
    {
        Path store = null;
        Map<String, String> variables = new LinkedHashMap<>();
        if (route.isHttp() && !isSet(PROXY, "sonar.scanner.proxy")) //$NON-NLS-1$
        {
            variables.put(PROXY + "HOST", route.host()); //$NON-NLS-1$
            variables.put(PROXY + "PORT", String.valueOf(route.port())); //$NON-NLS-1$
            if (route.hasCredentials())
            {
                variables.put(PROXY + "USER", route.user()); //$NON-NLS-1$
                variables.put(PROXY + "PASSWORD", route.password()); //$NON-NLS-1$
            }
        }
        if (!certificateFile.isEmpty() && !hasOwnStore()
            && !isSet(TRUST_STORE, "sonar.scanner.truststore")) //$NON-NLS-1$
        {
            try
            {
                store = write(Path.of(certificateFile));
                variables.put(TRUST_STORE + "PATH", store.toString()); //$NON-NLS-1$
                variables.put(TRUST_STORE + "PASSWORD", STORE_PASSWORD); //$NON-NLS-1$
            }
            catch (IOException | GeneralSecurityException | InvalidPathException e)
            {
                Platform.getLog(ScannerNetwork.class)
                    .warn("The scanner does not get the certificate file: " + e.getMessage(), e); //$NON-NLS-1$
            }
        }
        return new ScannerEnvironment(variables, store);
    }

    private boolean isSet(String variables, String properties)
    {
        return arguments.contains(properties)
            || inherited.keySet().stream().anyMatch(key -> key.startsWith(variables));
    }

    /** The scanner reads this file unless it is told another one. */
    private boolean hasOwnStore()
    {
        String home = inherited.get("SONAR_USER_HOME"); //$NON-NLS-1$
        Path folder = home != null ? Path.of(home)
            : Path.of(System.getProperty("user.home"), ".sonar"); //$NON-NLS-1$ //$NON-NLS-2$
        return Files.isRegularFile(folder.resolve("ssl").resolve("truststore.p12")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /** Every run has its own file, because another one may still read its. Java lets only the owner read it. */
    private static Path write(Path certificateFile) throws IOException, GeneralSecurityException
    {
        KeyStore certificates = Trust.store(CertificateFile.read(certificateFile));
        Path store = Files.createTempFile("sonarq-truststore", ".p12"); //$NON-NLS-1$ //$NON-NLS-2$
        try (OutputStream out = Files.newOutputStream(store))
        {
            certificates.store(out, STORE_PASSWORD.toCharArray());
            return store;
        }
        catch (IOException | GeneralSecurityException e)
        {
            Files.deleteIfExists(store);
            throw e;
        }
    }
}
