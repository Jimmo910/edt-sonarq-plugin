/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Collection;
import java.util.Date;
import java.util.List;

import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import javax.security.auth.x500.X500Principal;

/** What of a certificate is shown to the user. The texts come from a server that is not trusted. */
public final class CertificateNames
{
    private static final int MAX_LENGTH = 100;

    private static final int MAX_HOSTS = 3;

    /** The types of alternative names that are compared with the address of a server. */
    private static final List<Integer> HOST_TYPES = List.of(2, 7);

    private CertificateNames()
    {
    }

    /**
     * @param principal the owner or the issuer, not {@code null}
     * @return the common name, else the organisation, else everything, never {@code null}
     */
    public static String nameOf(X500Principal principal)
    {
        String whole = principal.getName();
        try
        {
            List<Rdn> parts = new LdapName(whole).getRdns();
            for (String type : List.of("CN", "O", "OU")) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            {
                for (Rdn part : parts)
                {
                    if (type.equalsIgnoreCase(part.getType()) && part.getValue() instanceof String value)
                    {
                        return readable(value);
                    }
                }
            }
        }
        catch (InvalidNameException e)
        {
            // The whole name is good enough.
        }
        return readable(whole);
    }

    /**
     * @param date the date, not {@code null}
     * @return the day in the format of the user, never {@code null}
     */
    public static String dayOf(Date date)
    {
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .format(date.toInstant().atZone(ZoneId.systemDefault()));
    }

    /** The first host names a certificate is made for. */
    static String hostsOf(X509Certificate certificate)
    {
        List<String> hosts = List.of();
        try
        {
            Collection<List<?>> names = certificate.getSubjectAlternativeNames();
            if (names != null)
            {
                hosts = names.stream().filter(name -> HOST_TYPES.contains(name.get(0)))
                    .map(name -> String.valueOf(name.get(1))).toList();
            }
        }
        catch (CertificateParsingException e)
        {
            // The common name is left.
        }
        if (hosts.isEmpty())
        {
            return nameOf(certificate.getSubjectX500Principal());
        }
        String shown = String.join(", ", hosts.subList(0, Math.min(MAX_HOSTS, hosts.size()))); //$NON-NLS-1$
        return readable(hosts.size() > MAX_HOSTS ? shown + "..." : shown); //$NON-NLS-1$
    }

    private static String readable(String text)
    {
        String line = text.replaceAll("[\\p{C}\\s]+", " ").strip(); //$NON-NLS-1$ //$NON-NLS-2$
        return line.length() > MAX_LENGTH ? line.substring(0, MAX_LENGTH) + "..." : line; //$NON-NLS-1$
    }
}
