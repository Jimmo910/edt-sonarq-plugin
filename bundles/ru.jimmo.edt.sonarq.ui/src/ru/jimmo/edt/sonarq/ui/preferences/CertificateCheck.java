/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.List;

import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.net.CertificateFile;
import ru.jimmo.edt.sonarq.core.net.CertificateNames;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tells what is in the certificate file of the settings; free of SWT, so it can be tested headless. */
final class CertificateCheck
{
    private CertificateCheck()
    {
    }

    /**
     * Reads the file, so not to be called in the UI thread.
     *
     * @param file the path, not {@code null}
     * @return the owner and the last day of the first certificate, or why the file cannot be used, never {@code null}
     */
    static String describe(String file)
    {
        List<X509Certificate> certificates;
        try
        {
            certificates = CertificateFile.read(Path.of(file));
        }
        catch (IOException | InvalidPathException e)
        {
            return NLS.bind(Messages.Settings_CertificateUnusable, e.getMessage());
        }
        // The one that is over needs attention, wherever it is in the chain.
        Date now = new Date();
        for (X509Certificate certificate : certificates)
        {
            if (certificate.getNotAfter().before(now))
            {
                return bind(Messages.Settings_CertificateExpired, certificate);
            }
        }
        String text = bind(Messages.Settings_CertificateValid, certificates.get(0));
        return certificates.size() == 1 ? text
            : text + ' ' + NLS.bind(Messages.Settings_CertificateCount, Integer.valueOf(certificates.size()));
    }

    private static String bind(String text, X509Certificate certificate)
    {
        return NLS.bind(text, CertificateNames.nameOf(certificate.getSubjectX500Principal()),
            CertificateNames.dayOf(certificate.getNotAfter()));
    }
}
