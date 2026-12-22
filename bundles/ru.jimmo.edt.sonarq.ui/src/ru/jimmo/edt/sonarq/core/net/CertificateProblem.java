/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.security.cert.CertificateException;

import ru.jimmo.edt.sonarq.core.client.FailureKind;

/** The reason why the certificate of a server was not accepted; travels as a cause through the TLS code of Java. */
final class CertificateProblem extends CertificateException
{
    private static final long serialVersionUID = 1L;

    private final FailureKind kind;

    private final String subject;

    CertificateProblem(FailureKind kind, String subject, String message, CertificateException cause)
    {
        super(message, cause);
        this.kind = kind;
        this.subject = subject;
    }

    FailureKind kind()
    {
        return kind;
    }

    String subject()
    {
        return subject;
    }
}
