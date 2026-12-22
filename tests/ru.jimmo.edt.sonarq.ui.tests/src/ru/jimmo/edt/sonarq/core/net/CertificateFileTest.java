/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

/** Tests for {@link CertificateFile} and {@link SystemCertificates}. */
public class CertificateFileTest
{
    private static final String BROKEN = "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n";

    private Path file;

    @Before
    public void setUp() throws IOException
    {
        file = Files.createTempFile("sonarq", ".pem");
    }

    @After
    public void tearDown() throws IOException
    {
        Files.deleteIfExists(file);
    }

    private static String nameIn(List<X509Certificate> certificates)
    {
        return CertificateNames.nameOf(certificates.get(0).getSubjectX500Principal());
    }

    @Test
    public void bothFormatsAreRead() throws IOException
    {
        TestCertificates certificates = TestCertificates.get();
        assertEquals(TestCertificates.ISSUER, nameIn(CertificateFile.read(certificates.issuerFile())));
        assertEquals(TestCertificates.ISSUER, nameIn(CertificateFile.read(certificates.binaryIssuerFile())));
    }

    @Test
    public void aChainWithOtherContentIsRead() throws IOException
    {
        TestCertificates certificates = TestCertificates.get();
        Files.writeString(file, "subject=CN = Example\n-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\n"
            + Files.readString(certificates.issuerFile()) + "\n# next\n"
            + Files.readString(certificates.expiredFile()));
        assertEquals(2, CertificateFile.read(file).size());
    }

    @Test
    public void whatIsNoCertificateIsRefused() throws IOException
    {
        assertThrows(IOException.class, () -> CertificateFile.read(file));
        Files.writeString(file, "hello");
        assertThrows(IOException.class, () -> CertificateFile.read(file));
        Files.writeString(file, BROKEN);
        assertThrows(IOException.class, () -> CertificateFile.read(file));
        assertThrows(IOException.class, () -> CertificateFile.read(file.resolveSibling("sonarq-no-such-file")));
        assertThrows(IOException.class, () -> CertificateFile.read(file.getParent()));
    }

    @Test
    public void oneBrokenCertificateDoesNotSpoilTheBundleOfTheSystem() throws IOException
    {
        Files.writeString(file, BROKEN + Files.readString(TestCertificates.get().issuerFile()));
        Set<X509Certificate> trusted = new LinkedHashSet<>();
        SystemCertificates.addBundle(List.of(file.resolveSibling("sonarq-no-such-file"), file), trusted);
        assertEquals(1, trusted.size());
    }

    @Test
    public void everySystemHasItsStores()
    {
        assertEquals(List.of("Windows-ROOT", "Windows-MY"), SystemCertificates.storesOf("Windows 11"));
        assertEquals(List.of("KeychainStore", "KeychainStore-ROOT"), SystemCertificates.storesOf("Mac OS X"));
        assertEquals(List.of(), SystemCertificates.storesOf("Linux"));
    }

    @Test
    public void theBundleOfLinuxIsTrusted() throws IOException
    {
        Path bundle = Path.of("/etc/ssl/certs/ca-certificates.crt");
        Assume.assumeTrue(Files.isReadable(bundle));
        List<X509Certificate> expected = CertificateFile.readBundle(bundle);
        assertFalse(expected.isEmpty());
        assertEquals(Set.of(), missing(expected, SystemCertificates.load()));
    }

    private static Set<X509Certificate> missing(List<X509Certificate> expected, Set<X509Certificate> trusted)
    {
        Set<X509Certificate> missing = new LinkedHashSet<>(expected);
        missing.removeAll(trusted);
        return missing;
    }
}
