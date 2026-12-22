/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads certificates from PEM files, also with several certificates and other content, and from binary CRT files. */
public final class CertificateFile
{
    /** Far more than any chain needs. */
    private static final long MAX_SIZE = 4L * 1024 * 1024;

    private static final Pattern PEM_BLOCK = Pattern.compile(
        "-----BEGIN (?:X509 )?CERTIFICATE-----([^-]*)-----END (?:X509 )?CERTIFICATE-----"); //$NON-NLS-1$

    private CertificateFile()
    {
    }

    /**
     * Reads a file the user has chosen.
     *
     * @param file the file, not {@code null}
     * @return the certificates in the order of the file, at least one, never {@code null}
     * @throws IOException if the file cannot be read, has no certificate or has a broken one
     */
    public static List<X509Certificate> read(Path file) throws IOException
    {
        if (!Files.isRegularFile(file))
        {
            throw new IOException("No such file: " + file); //$NON-NLS-1$
        }
        if (Files.size(file) > MAX_SIZE)
        {
            throw new IOException("Too large for a certificate: " + file); //$NON-NLS-1$
        }
        List<X509Certificate> certificates = parse(Files.readAllBytes(file), false);
        if (certificates.isEmpty())
        {
            throw new IOException("No certificate in " + file); //$NON-NLS-1$
        }
        return certificates;
    }

    /**
     * Reads the certificates of the operating system; one that Java does not understand is left out.
     *
     * @param bundle the PEM file, not {@code null}
     * @return the certificates, never {@code null}
     * @throws IOException if the file cannot be read
     */
    static List<X509Certificate> readBundle(Path bundle) throws IOException
    {
        return parse(Files.readAllBytes(bundle), true);
    }

    private static List<X509Certificate> parse(byte[] content, boolean lenient) throws IOException
    {
        List<X509Certificate> certificates = new ArrayList<>();
        Matcher blocks = PEM_BLOCK.matcher(new String(content, StandardCharsets.ISO_8859_1));
        boolean pem = false;
        while (blocks.find())
        {
            pem = true;
            try
            {
                certificates.addAll(decode(Base64.getMimeDecoder().decode(blocks.group(1))));
            }
            catch (CertificateException | IllegalArgumentException e)
            {
                if (!lenient)
                {
                    throw new IOException("Broken certificate: " + e.getMessage(), e); //$NON-NLS-1$
                }
            }
        }
        if (!pem && !lenient)
        {
            try
            {
                certificates.addAll(decode(content));
            }
            catch (CertificateException e)
            {
                throw new IOException("Not a certificate: " + e.getMessage(), e); //$NON-NLS-1$
            }
        }
        return certificates;
    }

    private static List<X509Certificate> decode(byte[] content) throws CertificateException
    {
        List<X509Certificate> certificates = new ArrayList<>();
        for (Certificate certificate : CertificateFactory.getInstance("X.509") //$NON-NLS-1$
            .generateCertificates(new ByteArrayInputStream(content)))
        {
            if (certificate instanceof X509Certificate x509)
            {
                certificates.add(x509);
            }
        }
        return certificates;
    }
}
