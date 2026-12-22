/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;

import org.eclipse.core.runtime.Platform;

/**
 * The certificates the connections of the plug-in trust.
 *
 * @param stamp the state of the certificate file it was made from, not {@code null}
 * @param context makes the TLS connections, not {@code null}
 * @param problem why the certificate file is not used, empty when it is or when there is none, not {@code null}
 */
record Trust(Stamp stamp, SSLContext context, String problem)
{
    /**
     * Makes the trust. A certificate file that cannot be used does not stop servers that do not need it.
     *
     * @param file the certificate file of the user, empty for none, not {@code null}
     * @param system the certificates of Java and of the operating system, not {@code null}
     * @return the trust, never {@code null}
     * @throws IOException if Java cannot make TLS connections with it
     */
    static Trust of(String file, Set<X509Certificate> system) throws IOException
    {
        Stamp stamp = Stamp.of(file);
        String problem = ""; //$NON-NLS-1$
        List<X509Certificate> own = List.of();
        if (!file.isEmpty())
        {
            try
            {
                own = CertificateFile.read(Path.of(file));
            }
            catch (IOException | InvalidPathException e)
            {
                problem = String.valueOf(e.getMessage());
            }
        }
        try
        {
            KeyStore trusted = store(own);
            add(system, trusted);
            SSLContext context = SSLContext.getInstance("TLS"); //$NON-NLS-1$
            context.init(clientKeys(), new TrustManager[] { new ExplainingTrustManager(trusted) }, null);
            return new Trust(stamp, context, problem);
        }
        catch (GeneralSecurityException e)
        {
            throw new IOException("Cannot prepare TLS connections: " + e.getMessage(), e); //$NON-NLS-1$
        }
    }

    /**
     * @param certificates the certificates, not {@code null}
     * @return a new key store with them, never {@code null}
     * @throws GeneralSecurityException if Java cannot keep them
     * @throws IOException if Java cannot keep them
     */
    static KeyStore store(Collection<X509Certificate> certificates) throws GeneralSecurityException, IOException
    {
        KeyStore store = KeyStore.getInstance("PKCS12"); //$NON-NLS-1$
        store.load(null, null);
        add(certificates, store);
        return store;
    }

    private static void add(Collection<X509Certificate> certificates, KeyStore store) throws GeneralSecurityException
    {
        for (X509Certificate certificate : certificates)
        {
            store.setCertificateEntry("c" + store.size(), certificate); //$NON-NLS-1$
        }
    }

    /** The certificate of the user, if EDT was started with one, as in the default TLS connections of Java. */
    private static KeyManager[] clientKeys()
    {
        String file = System.getProperty("javax.net.ssl.keyStore", ""); //$NON-NLS-1$ //$NON-NLS-2$
        if (file.isEmpty() || !new File(file).isFile())
        {
            return null;
        }
        try
        {
            char[] password =
                System.getProperty("javax.net.ssl.keyStorePassword", "").toCharArray(); //$NON-NLS-1$ //$NON-NLS-2$
            KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            factory.init(KeyStore.getInstance(new File(file), password), password);
            return factory.getKeyManagers();
        }
        catch (GeneralSecurityException | IOException e)
        {
            Platform.getLog(Trust.class)
                .warn("Cannot read the key store of EDT: " + e.getClass().getName()); //$NON-NLS-1$
            return null;
        }
    }

    String file()
    {
        return stamp.file();
    }

    /**
     * Tells whether a file is still the same.
     *
     * @param file the path, empty for none, not {@code null}
     * @param size the size, negative when it cannot be read
     * @param modified the time of the last change, or {@code null}
     */
    record Stamp(String file, long size, FileTime modified)
    {
        static Stamp of(String file)
        {
            if (!file.isEmpty())
            {
                try
                {
                    BasicFileAttributes found = Files.readAttributes(Path.of(file), BasicFileAttributes.class);
                    return new Stamp(file, found.size(), found.lastModifiedTime());
                }
                catch (IOException | InvalidPathException e)
                {
                    // It may appear later.
                }
            }
            return new Stamp(file, -1, null);
        }
    }
}
