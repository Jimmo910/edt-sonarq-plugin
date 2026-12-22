/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

import ru.jimmo.edt.sonarq.core.analysis.SecretScrubber;

/**
 * The way to a server: directly or through a proxy.
 *
 * @param type the kind of the way, not {@code null}
 * @param host the host of the proxy, empty for the direct way, not {@code null}
 * @param port the port of the proxy
 * @param user the user name for the proxy, empty when it wants none, not {@code null}
 * @param password the password for the proxy, not {@code null}
 */
public record ProxyRoute(Type type, String host, int port, String user, String password)
{
    /** The direct way. */
    public static final ProxyRoute DIRECT =
        new ProxyRoute(Type.DIRECT, "", 0, "", ""); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

    /** Kinds of ways. */
    public enum Type
    {
        /** No proxy. */
        DIRECT,
        /** An HTTP proxy, for https addresses with a tunnel. */
        HTTP,
        /** A SOCKS proxy, which the HTTP client of Java cannot use. */
        SOCKS
    }

    /** Rejects {@code null}. */
    public ProxyRoute
    {
        Objects.requireNonNull(type);
        Objects.requireNonNull(host);
        Objects.requireNonNull(user);
        Objects.requireNonNull(password);
    }

    boolean isHttp()
    {
        return type == Type.HTTP;
    }

    boolean hasCredentials()
    {
        return !user.isEmpty();
    }

    /** Resolves the host name, which may take time. */
    Proxy proxy()
    {
        return isHttp() ? new Proxy(Proxy.Type.HTTP, new InetSocketAddress(host, port)) : Proxy.NO_PROXY;
    }

    /** Leaves out what stands before the host and may be a password. */
    String address()
    {
        return host.substring(host.lastIndexOf('@') + 1) + ':' + port;
    }

    /** The value of the {@code Proxy-Authorization} header. */
    String authorization()
    {
        return "Basic " + Base64.getEncoder() //$NON-NLS-1$
            .encodeToString((user + ':' + password).getBytes(StandardCharsets.UTF_8));
    }

    /** Leaves the user name and the password out. */
    @Override
    public String toString()
    {
        if (type == Type.DIRECT)
        {
            return type.name();
        }
        String credentials = hasCredentials() ? ' ' + SecretScrubber.REDACTED : ""; //$NON-NLS-1$
        return type.name() + ' ' + address() + credentials;
    }
}
