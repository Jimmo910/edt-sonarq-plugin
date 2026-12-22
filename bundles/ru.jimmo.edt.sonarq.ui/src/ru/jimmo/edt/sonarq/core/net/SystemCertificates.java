/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import org.eclipse.core.runtime.Platform;

/** Collects the certificates Java and the operating system trust. Reads files and system stores, so it takes time. */
final class SystemCertificates
{
    /** The first one that exists is read: Debian, Red Hat, SUSE, Alpine. */
    private static final List<String> LINUX_BUNDLES = List.of("/etc/ssl/certs/ca-certificates.crt", //$NON-NLS-1$
        "/etc/pki/tls/certs/ca-bundle.crt", //$NON-NLS-1$
        "/etc/pki/ca-trust/extracted/pem/tls-ca-bundle.pem", //$NON-NLS-1$
        "/etc/ssl/ca-bundle.pem", "/etc/ssl/cert.pem"); //$NON-NLS-1$ //$NON-NLS-2$

    private SystemCertificates()
    {
    }

    /**
     * @return the certificates of Java, or of the store set by {@code javax.net.ssl.trustStore}, and of the operating
     *     system, never {@code null}
     */
    static Set<X509Certificate> load()
    {
        Set<X509Certificate> trusted = new LinkedHashSet<>();
        addJava(trusted);
        List<String> stores = storesOf(System.getProperty("os.name", "")); //$NON-NLS-1$ //$NON-NLS-2$
        for (String store : stores)
        {
            addStore(store, trusted);
        }
        if (stores.isEmpty())
        {
            addBundle(LINUX_BUNDLES.stream().map(Path::of).toList(), trusted);
        }
        return trusted;
    }

    /**
     * Names the key stores through which Java shows the certificates of the operating system.
     *
     * @param system the name of the operating system, not {@code null}
     * @return the types of the key stores, never {@code null}
     */
    static List<String> storesOf(String system)
    {
        String name = system.toLowerCase(Locale.ROOT);
        if (name.startsWith("win")) //$NON-NLS-1$
        {
            return List.of("Windows-ROOT", "Windows-MY"); //$NON-NLS-1$ //$NON-NLS-2$
        }
        if (name.startsWith("mac")) //$NON-NLS-1$
        {
            return List.of("KeychainStore", "KeychainStore-ROOT"); //$NON-NLS-1$ //$NON-NLS-2$
        }
        return List.of();
    }

    private static void addJava(Set<X509Certificate> trusted)
    {
        try
        {
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init((KeyStore)null);
            for (TrustManager manager : factory.getTrustManagers())
            {
                if (manager instanceof X509TrustManager x509)
                {
                    trusted.addAll(List.of(x509.getAcceptedIssuers()));
                }
            }
        }
        catch (GeneralSecurityException | RuntimeException e)
        {
            unreadable("the certificates of Java", e); //$NON-NLS-1$
        }
    }

    /** Takes only the entries Java calls trusted: a personal certificate with a key vouches for nobody else. */
    private static void addStore(String type, Set<X509Certificate> trusted)
    {
        try
        {
            KeyStore store = KeyStore.getInstance(type);
            store.load(null, null);
            for (String alias : Collections.list(store.aliases()))
            {
                if (store.isCertificateEntry(alias) && store.getCertificate(alias) instanceof X509Certificate x509)
                {
                    trusted.add(x509);
                }
            }
        }
        catch (GeneralSecurityException | IOException | RuntimeException e)
        {
            unreadable(type, e);
        }
    }

    static void addBundle(List<Path> candidates, Set<X509Certificate> trusted)
    {
        for (Path bundle : candidates)
        {
            if (Files.isReadable(bundle))
            {
                try
                {
                    trusted.addAll(CertificateFile.readBundle(bundle));
                    return;
                }
                catch (IOException e)
                {
                    unreadable(bundle.toString(), e);
                }
            }
        }
    }

    private static void unreadable(String source, Exception e)
    {
        Platform.getLog(SystemCertificates.class)
            .warn("Cannot read " + source + ": " + e, e); //$NON-NLS-1$ //$NON-NLS-2$
    }
}
