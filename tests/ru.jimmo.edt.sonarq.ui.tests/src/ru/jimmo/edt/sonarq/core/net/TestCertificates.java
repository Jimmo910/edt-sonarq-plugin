/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/** Certificates of a private issuer, made by the keytool of the JDK in a temporary folder on the first use. */
public final class TestCertificates
{
    /** The name of the issuer. */
    public static final String ISSUER = "Example Test CA";

    /** The name of the server in the good, the expired and the future certificate, besides localhost. */
    public static final String HOST = "sonar.example.com";

    /** The aliases. */
    public static final String GOOD = "good";

    /** For another host. */
    public static final String OTHER_HOST = "other";

    /** Not valid any more. */
    public static final String EXPIRED = "expired";

    /** Not valid yet. */
    public static final String FUTURE = "future";

    private static final String PASSWORD = "password";

    private static TestCertificates instance;

    private final Path folder;

    private TestCertificates() throws IOException
    {
        folder = Files.createTempDirectory("sonarq-certificates");
        folder.toFile().deleteOnExit();
        generate("ca", "CN=" + ISSUER + ", O=Example", List.of("-ext", "bc:c", "-validity", "30"));
        generate("unrelated", "CN=Unrelated CA", List.of("-ext", "bc:c", "-validity", "30"));
        String names = "san=dns:localhost,dns:" + HOST + ",ip:127.0.0.1";
        generate(GOOD, "CN=server", signed(names, "-1d", "20"));
        generate(OTHER_HOST, "CN=server", signed("san=dns:other.example.com", "-1d", "20"));
        generate(EXPIRED, "CN=server", signed(names, "-10d", "5"));
        generate(FUTURE, "CN=server", signed(names, "+5d", "5"));
        keytool(List.of("-exportcert", "-rfc", "-alias", "ca", "-file", issuerFile().toString()));
        keytool(List.of("-exportcert", "-rfc", "-alias", "unrelated", "-file",
            folder.resolve("unrelated.pem").toString()));
        keytool(List.of("-exportcert", "-alias", "ca", "-file", folder.resolve("ca.der").toString()));
        keytool(List.of("-exportcert", "-rfc", "-alias", EXPIRED, "-file", folder.resolve("expired.pem").toString()));
    }

    /** Makes them once. */
    public static synchronized TestCertificates get() throws IOException
    {
        if (instance == null)
        {
            instance = new TestCertificates();
        }
        return instance;
    }

    /** What a system trusts that does not know the issuer; without any certificate Java refuses to check at all. */
    static Set<X509Certificate> system()
    {
        try
        {
            return Set.copyOf(CertificateFile.read(get().folder.resolve("unrelated.pem")));
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }

    /** The certificate of the issuer as PEM. */
    public Path issuerFile()
    {
        return folder.resolve("ca.pem");
    }

    /** The certificate of the issuer in the binary form. */
    public Path binaryIssuerFile()
    {
        return folder.resolve("ca.der");
    }

    /** The expired certificate as PEM. */
    public Path expiredFile()
    {
        return folder.resolve("expired.pem");
    }

    /** What a server with the certificate of this alias needs. */
    SSLContext serverContext(String alias) throws IOException, GeneralSecurityException
    {
        KeyStore all = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store()))
        {
            all.load(in, PASSWORD.toCharArray());
        }
        KeyStore one = KeyStore.getInstance("PKCS12");
        one.load(null, null);
        one.setKeyEntry(alias, all.getKey(alias, PASSWORD.toCharArray()), PASSWORD.toCharArray(),
            all.getCertificateChain(alias));
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(one, PASSWORD.toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keys.getKeyManagers(), null, null);
        return context;
    }

    private Path store()
    {
        return folder.resolve("store.p12");
    }

    private static List<String> signed(String names, String start, String days)
    {
        return List.of("-signer", "ca", "-ext", names, "-startdate", start, "-validity", days);
    }

    private void generate(String alias, String name, List<String> more) throws IOException
    {
        List<String> arguments = new ArrayList<>(List.of("-genkeypair", "-alias", alias, "-keyalg", "EC", "-groupname",
            "secp256r1", "-dname", name));
        arguments.addAll(more);
        keytool(arguments);
    }

    private void keytool(List<String> arguments) throws IOException
    {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(arguments);
        command.addAll(List.of("-keystore", store().toString(), "-storetype", "PKCS12", "-storepass", PASSWORD));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try
        {
            if (!process.waitFor(1, TimeUnit.MINUTES) || process.exitValue() != 0)
            {
                throw new IOException("keytool: " + output);
            }
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }
}
