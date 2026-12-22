/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import ru.jimmo.edt.sonarq.core.analysis.SecretScrubber;
import ru.jimmo.edt.sonarq.core.client.FailureKind;

/** Tells failures of the proxy and of the certificate from other ones. */
final class Failures
{
    /**
     * Java reads it once, when its HTTP clients are loaded, for all of them together. Without it the Basic scheme is
     * not used for tunnels, that is for https addresses.
     */
    static final String TUNNEL_SCHEMES = "jdk.http.auth.tunneling.disabledSchemes"; //$NON-NLS-1$

    private static final String BASIC = "basic"; //$NON-NLS-1$

    /** How a refused tunnel is reported by {@code HttpClient} and by {@code HttpURLConnection}. */
    private static final List<String> TUNNEL_REFUSED =
        List.of("Tunnel failed", "Unable to tunnel through proxy"); //$NON-NLS-1$ //$NON-NLS-2$

    private Failures()
    {
    }

    static <T extends Throwable> T find(Throwable failure, Class<T> type)
    {
        for (Throwable current = failure; current != null; current = current.getCause())
        {
            if (type.isInstance(current))
            {
                return type.cast(current);
            }
        }
        return null;
    }

    /**
     * Explains a failure when the proxy or the certificate is the reason.
     *
     * @param failure the failure, not {@code null}
     * @param route the way that was used, not {@code null}
     * @param trust the certificates that were trusted, not {@code null}
     * @return a {@link ConnectionException}, or the same failure when there is nothing to add
     */
    static Throwable explain(Throwable failure, ProxyRoute route, Trust trust)
    {
        CertificateProblem certificate = find(failure, CertificateProblem.class);
        if (certificate != null)
        {
            boolean fileMissing = certificate.kind() == FailureKind.CERTIFICATE_ISSUER && !trust.problem().isEmpty();
            return fileMissing
                ? new ConnectionException(FailureKind.CERTIFICATE_FILE, trust.file(),
                    trust.problem() + "; " + certificate.getMessage(), failure) //$NON-NLS-1$
                : new ConnectionException(certificate.kind(), certificate.subject(), certificate.getMessage(),
                    failure);
        }
        if (!route.isHttp())
        {
            return failure;
        }
        if (isConnectFailure(failure))
        {
            return ofProxy(FailureKind.PROXY_UNREACHABLE, route, failure);
        }
        String message = String.valueOf(failure.getMessage());
        return TUNNEL_REFUSED.stream().anyMatch(message::startsWith)
            ? ofProxy(FailureKind.PROXY_REFUSED, route, failure) : failure;
    }

    /** With a proxy only the proxy itself is looked up and connected to. */
    private static boolean isConnectFailure(Throwable failure)
    {
        SocketTimeoutException timeout = find(failure, SocketTimeoutException.class);
        return Stream.of(ConnectException.class, NoRouteToHostException.class, UnknownHostException.class,
            UnresolvedAddressException.class, HttpConnectTimeoutException.class)
            .anyMatch(type -> find(failure, type) != null)
            || timeout != null && String.valueOf(timeout.getMessage()).toLowerCase(Locale.ROOT)
                .startsWith("connect"); //$NON-NLS-1$
    }

    static ConnectionException ofProxy(FailureKind kind, ProxyRoute route, Throwable failure)
    {
        String detail = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        return new ConnectionException(kind, route.address(),
            SecretScrubber.scrub(detail, route.password()) + ", proxy " + route.address(), failure); //$NON-NLS-1$
    }

    /**
     * Explains the answer 407 of a proxy.
     *
     * @param route the way through the proxy, not {@code null}
     * @param tunnel whether the server has an https address
     * @param challenges the {@code Proxy-Authenticate} headers, not {@code null}
     * @param basicOnly whether the client knows no other scheme than Basic
     * @param cause the failure, or {@code null}
     * @return the explanation, never {@code null}
     */
    static ConnectionException authentication(ProxyRoute route, boolean tunnel, List<String> challenges,
        boolean basicOnly, Throwable cause)
    {
        List<String> schemes = challenges.stream()
            .map(challenge -> challenge.strip().split("[\\s,]", 2)[0]) //$NON-NLS-1$
            .filter(scheme -> !scheme.isEmpty()).distinct().toList();
        boolean basic = schemes.isEmpty() || schemes.stream().anyMatch(BASIC::equalsIgnoreCase);
        FailureKind kind = FailureKind.PROXY_AUTHENTICATION;
        if (basicOnly && !basic)
        {
            kind = FailureKind.PROXY_SCHEME;
        }
        else if (basic && route.hasCredentials() && tunnel && isBasicDisabledForTunnels())
        {
            kind = FailureKind.PROXY_PASSWORD_BLOCKED;
        }
        String user = route.hasCredentials() ? "set" : "not set"; //$NON-NLS-1$ //$NON-NLS-2$
        return new ConnectionException(kind, route.address(), "HTTP 407, proxy " + route.address() //$NON-NLS-1$
            + ", schemes " + schemes + ", user name " + user, cause); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static boolean isBasicDisabledForTunnels()
    {
        String disabled = System.getProperty(TUNNEL_SCHEMES);
        return disabled == null || Stream.of(disabled.split(",")).map(String::strip) //$NON-NLS-1$
            .anyMatch(BASIC::equalsIgnoreCase);
    }
}
