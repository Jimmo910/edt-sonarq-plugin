/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.PKIXReason;
import java.security.cert.X509Certificate;

import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509ExtendedTrustManager;

import ru.jimmo.edt.sonarq.core.client.FailureKind;

/**
 * Leaves the decision to the trust manager of Java, including the check of the host name, and adds to a refusal what is
 * wrong with the certificate. Java checks the name only for a connection that asks for it, so a server on any other one
 * is refused.
 */
final class ExplainingTrustManager extends X509ExtendedTrustManager
{
    private final X509ExtendedTrustManager checker;

    /**
     * @param trusted the certificates to trust, not {@code null}
     * @throws GeneralSecurityException if Java cannot use them
     */
    ExplainingTrustManager(KeyStore trusted) throws GeneralSecurityException
    {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trusted);
        X509ExtendedTrustManager found = null;
        for (TrustManager manager : factory.getTrustManagers())
        {
            if (found == null && manager instanceof X509ExtendedTrustManager extended)
            {
                found = extended;
            }
        }
        if (found == null)
        {
            // Another kind of trust manager would not check the host name.
            throw new GeneralSecurityException("No suitable trust manager"); //$NON-NLS-1$
        }
        checker = found;
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine)
        throws CertificateException
    {
        requireHostCheck(engine == null ? null : engine.getSSLParameters());
        try
        {
            checker.checkServerTrusted(chain, authType, engine);
        }
        catch (CertificateException e)
        {
            throw explain(chain, authType, e);
        }
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket)
        throws CertificateException
    {
        requireHostCheck(socket instanceof SSLSocket tls ? tls.getSSLParameters() : null);
        try
        {
            checker.checkServerTrusted(chain, authType, socket);
        }
        catch (CertificateException e)
        {
            throw explain(chain, authType, e);
        }
    }

    /** Always refuses, because nothing is known about the connection. */
    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException
    {
        requireHostCheck(null);
    }

    private static void requireHostCheck(SSLParameters connection) throws CertificateException
    {
        if (connection == null || !HostCheckingSocketFactory.HTTPS
            .equalsIgnoreCase(connection.getEndpointIdentificationAlgorithm()))
        {
            throw new CertificateException("The connection does not check the host name"); //$NON-NLS-1$
        }
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine)
        throws CertificateException
    {
        checker.checkClientTrusted(chain, authType, engine);
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket)
        throws CertificateException
    {
        checker.checkClientTrusted(chain, authType, socket);
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException
    {
        checker.checkClientTrusted(chain, authType);
    }

    @Override
    public X509Certificate[] getAcceptedIssuers()
    {
        return checker.getAcceptedIssuers();
    }

    private CertificateException explain(X509Certificate[] chain, String authType, CertificateException refusal)
    {
        if (isTrustedForAnotherHost(chain, authType, refusal))
        {
            return new CertificateProblem(FailureKind.CERTIFICATE_HOST, CertificateNames.hostsOf(chain[0]),
                refusal.getMessage(), refusal);
        }
        // An expired certificate is often reported as one of an unknown issuer.
        for (X509Certificate certificate : chain)
        {
            String owner = CertificateNames.nameOf(certificate.getSubjectX500Principal());
            try
            {
                certificate.checkValidity();
            }
            catch (CertificateExpiredException e)
            {
                String day = CertificateNames.dayOf(certificate.getNotAfter());
                return new CertificateProblem(FailureKind.CERTIFICATE_EXPIRED, day,
                    "The certificate of " + owner + " expired on " + day, refusal); //$NON-NLS-1$ //$NON-NLS-2$
            }
            catch (CertificateNotYetValidException e)
            {
                String day = CertificateNames.dayOf(certificate.getNotBefore());
                return new CertificateProblem(FailureKind.CERTIFICATE_NOT_YET_VALID, day,
                    "The certificate of " + owner + " is valid from " + day, refusal); //$NON-NLS-1$ //$NON-NLS-2$
            }
        }
        if (hasUnknownIssuer(refusal))
        {
            X509Certificate last = chain[chain.length - 1];
            return new CertificateProblem(FailureKind.CERTIFICATE_ISSUER,
                CertificateNames.nameOf(last.getIssuerX500Principal()),
                refusal.getMessage() + "; issuer: " + last.getIssuerX500Principal().getName(), refusal); //$NON-NLS-1$
        }
        return refusal;
    }

    /** Java has no type for this refusal, but without a connection the same check leaves the name out. */
    private boolean isTrustedForAnotherHost(X509Certificate[] chain, String authType, CertificateException refusal)
    {
        try
        {
            checker.checkServerTrusted(chain, authType);
        }
        catch (CertificateException e)
        {
            return false;
        }
        return Failures.find(refusal, CertPathValidatorException.class) == null;
    }

    private static boolean hasUnknownIssuer(CertificateException refusal)
    {
        CertPathValidatorException path = Failures.find(refusal, CertPathValidatorException.class);
        return path != null ? path.getReason() == PKIXReason.NO_TRUST_ANCHOR
            : Failures.find(refusal, CertPathBuilderException.class) != null;
    }
}
