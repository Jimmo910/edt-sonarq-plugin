/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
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
        assertEquals(List.of("Windows-ROOT"), SystemCertificates.storesOf("Windows 11"));
        assertEquals(List.of("KeychainStore", "KeychainStore-ROOT"), SystemCertificates.storesOf("Mac OS X"));
        assertEquals(List.of(), SystemCertificates.storesOf("Linux"));
    }

    /** An attribute as the keychain gives it. */
    private record Attribute(String name, String value) implements KeyStore.Entry.Attribute
    {
        @Override
        public String getName()
        {
            return name;
        }

        @Override
        public String getValue()
        {
            return value;
        }
    }

    private static KeyStore.Entry entry(KeyStore.Entry.Attribute... attributes) throws IOException
    {
        return new KeyStore.TrustedCertificateEntry(
            CertificateFile.read(TestCertificates.get().issuerFile()).get(0), Set.of(attributes));
    }

    private static boolean isTrustedInKeychain(String purposes) throws IOException
    {
        // The other attribute mentions every policy, also the ones that are refused.
        return SystemCertificates.isTrustedForServers("KeychainStore",
            entry(new Attribute("2.16.840.1.113894.746875.1.1", purposes),
                new Attribute("trustSettings", "[{SecPolicyOid=1.2.840.113635.100.1.3}]")));
    }

    @Test
    public void theKeychainIsTrustedOnlyForWhatItSays() throws IOException
    {
        assertTrue("everything", isTrustedInKeychain("2.5.29.37.0"));
        assertTrue("servers", isTrustedInKeychain("1.3.6.1.5.5.7.3.1"));
        assertTrue("SSL", isTrustedInKeychain("1.2.840.113635.100.1.3"));
        assertTrue("mail and SSL", isTrustedInKeychain("[1.2.840.113635.100.1.8, 1.2.840.113635.100.1.3]"));
        assertFalse("mail", isTrustedInKeychain("1.2.840.113635.100.1.8"));
        assertFalse("mail and code", isTrustedInKeychain("[1.2.840.113635.100.1.8, 1.2.840.113635.100.1.16]"));
        assertFalse("a longer number", isTrustedInKeychain("1.2.840.113635.100.1.30"));
        assertFalse("nothing is said", SystemCertificates.isTrustedForServers("KeychainStore-ROOT", entry()));
        assertTrue("Windows says nothing", SystemCertificates.isTrustedForServers("Windows-ROOT", entry()));
        assertFalse(SystemCertificates.isTrustedForServers("Windows-ROOT", null));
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
