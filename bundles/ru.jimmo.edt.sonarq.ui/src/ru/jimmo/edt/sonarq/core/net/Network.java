/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.net.Authenticator;
import java.net.HttpURLConnection;
import java.net.PasswordAuthentication;
import java.net.URI;
import java.net.URLConnection;
import java.net.http.HttpClient;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

import javax.net.ssl.HttpsURLConnection;

import ru.jimmo.edt.sonarq.core.client.FailureKind;

/**
 * The one place that sets up the outgoing connections of the plug-in: the way through the proxy, the trusted
 * certificates and the explanation of what went wrong with them.
 *
 * <p>The credentials for a proxy are sent to this proxy only. Nothing here changes a setting of the whole Java process.
 */
public final class Network
{
    private static final int CONNECT_TIMEOUT_MILLIS = 30_000;

    private static final int READ_TIMEOUT_MILLIS = 60_000;

    /** How many redirects a download follows, as many as Java does. */
    private static final int MAX_REDIRECTS = 20;

    private static volatile Network current = direct();

    private final ProxySettings proxies;

    private final Supplier<String> certificateFile;

    private final Supplier<Set<X509Certificate>> system;

    /**
     * @param proxies the proxy settings, not {@code null}
     * @param certificateFile gives the path of the additional certificate file, empty for none, not {@code null}
     */
    public Network(ProxySettings proxies, Supplier<String> certificateFile)
    {
        this(proxies, certificateFile, SystemCertificates::load);
    }

    Network(ProxySettings proxies, Supplier<String> certificateFile, Supplier<Set<X509Certificate>> system)
    {
        this.proxies = Objects.requireNonNull(proxies);
        this.certificateFile = Objects.requireNonNull(certificateFile);
        this.system = Objects.requireNonNull(system);
    }

    /**
     * @return connections without a proxy and an additional certificate, never {@code null}
     */
    public static Network direct()
    {
        return new Network(_ -> ProxyRoute.DIRECT, () -> ""); //$NON-NLS-1$
    }

    /**
     * @return what the plug-in uses, never {@code null}
     */
    public static Network current()
    {
        return current;
    }

    /**
     * @param network what the plug-in uses from now on, not {@code null}
     */
    public static void use(Network network)
    {
        current = Objects.requireNonNull(network);
    }

    /**
     * @param file the path of a certificate file that may not be saved yet, empty for none, not {@code null}
     * @return the same connections with this file, never {@code null}
     */
    public Network withCertificateFile(String file)
    {
        return new Network(proxies, () -> file, system);
    }

    /**
     * Creates a client. Neither this nor its {@code sendAsync} waits for the settings or the certificates: they are
     * read in the background of each request, within its timeout. The caller closes the client.
     *
     * @param connectTimeout how long to wait for a connection, positive, not {@code null}. For one through a proxy it
     *     is a little shorter, so that a silent proxy is reported as such and not as a silent server
     * @param redirects which redirects are followed, not {@code null}
     * @return the client, never {@code null}
     */
    public HttpClient newHttpClient(Duration connectTimeout, HttpClient.Redirect redirects)
    {
        return new NetworkHttpClient(this, connectTimeout, redirects);
    }

    /**
     * Opens a download. Waits at most half a minute for the connection and a minute for each piece of data. Asks the
     * proxy settings for every address a redirect leads to, and never goes from https to http.
     *
     * @param address the address, not {@code null}
     * @return the content, never {@code null}; the caller closes it
     * @throws ConnectionException if the proxy or the certificate is the reason of a failure
     * @throws IOException if the download fails
     */
    public InputStream open(String address) throws IOException
    {
        URI uri = URI.create(address);
        Trust trust = loadTrust();
        for (int followed = 0; followed <= MAX_REDIRECTS; followed++)
        {
            ProxyRoute route = routeFor(uri);
            URLConnection connection = connect(uri, route, trust);
            InputStream content;
            try
            {
                content = connection.getInputStream();
            }
            catch (IOException e)
            {
                throw explained(e, connection, route, trust);
            }
            if (!(connection instanceof HttpURLConnection http) || !Redirects.isRedirect(http.getResponseCode()))
            {
                return content;
            }
            content.close();
            URI target = Redirects.target(uri, http.getHeaderField("Location")); //$NON-NLS-1$
            if (!Redirects.isAllowed(HttpClient.Redirect.NORMAL, uri, target))
            {
                throw new IOException("Redirect to an address that is not allowed"); //$NON-NLS-1$
            }
            uri = target;
        }
        throw new IOException("Too many redirects"); //$NON-NLS-1$
    }

    private static URLConnection connect(URI uri, ProxyRoute route, Trust trust) throws IOException
    {
        URLConnection connection = uri.toURL().openConnection(route.proxy());
        connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        connection.setReadTimeout(READ_TIMEOUT_MILLIS);
        if (connection instanceof HttpURLConnection http)
        {
            http.setInstanceFollowRedirects(false);
            http.setAuthenticator(new ProxyAuthenticator(route));
        }
        if (connection instanceof HttpsURLConnection https)
        {
            https.setSSLSocketFactory(new HostCheckingSocketFactory(trust.context().getSocketFactory()));
        }
        return connection;
    }

    private static IOException explained(IOException failure, URLConnection connection, ProxyRoute route, Trust trust)
    {
        if (route.isHttp())
        {
            // After a failure these only read what has been received.
            String status = String.valueOf(connection.getHeaderField(0));
            if (status.matches("HTTP/\\S+ 407.*")) //$NON-NLS-1$
            {
                List<String> challenges = connection.getHeaderFields().entrySet().stream()
                    .filter(header -> "Proxy-Authenticate".equalsIgnoreCase(header.getKey())) //$NON-NLS-1$
                    .flatMap(header -> header.getValue().stream()).toList();
                return Failures.authentication(route, connection instanceof HttpsURLConnection, challenges, false,
                    failure);
            }
        }
        return Failures.explain(failure, route, trust) instanceof ConnectionException known ? known : failure;
    }

    /**
     * Tells the scanner, a process of its own, about the proxy and the additional certificates.
     *
     * @param serverUrl the address of the server, not {@code null}
     * @param inherited the environment the scanner gets anyway; its settings win, not {@code null}
     * @param arguments the arguments the user has set for the scanner; their settings win, not {@code null}
     * @return the variables to add and the file that has to be deleted after the run, never {@code null}
     * @throws ConnectionException if the proxy settings cannot be used
     */
    public ScannerEnvironment scannerEnvironment(String serverUrl, Map<String, String> inherited, String arguments)
        throws ConnectionException
    {
        return new ScannerNetwork(inherited, arguments).environment(ask(URI.create(serverUrl)), certificateFile.get());
    }

    /** Asks the settings, and refuses a proxy that would silently be passed by. */
    ProxyRoute routeFor(URI uri) throws ConnectionException
    {
        ProxyRoute route = ask(uri);
        if (route.type() == ProxyRoute.Type.SOCKS)
        {
            throw new ConnectionException(FailureKind.PROXY_SOCKS, route.address(),
                "SOCKS proxy " + route.address() + " for " + uri.getHost(), null); //$NON-NLS-1$ //$NON-NLS-2$
        }
        return route;
    }

    /** Settings that cannot be used must not lead past the proxy the user wants. */
    private ProxyRoute ask(URI uri) throws ConnectionException
    {
        ProxyRoute route;
        try
        {
            route = proxies.routeFor(uri);
        }
        catch (CancellationException e)
        {
            throw new ConnectionException(FailureKind.INTERRUPTED, "", //$NON-NLS-1$
                "The request was interrupted", e); //$NON-NLS-1$
        }
        catch (RuntimeException | LinkageError e)
        {
            // Only the type: the message and the stack trace may quote an address with a password.
            throw new ConnectionException(FailureKind.PROXY_SETTINGS, "", //$NON-NLS-1$
                "Cannot read the proxy settings: " + e.getClass().getName(), null); //$NON-NLS-1$
        }
        if (route.host().indexOf('@') >= 0)
        {
            throw new ConnectionException(FailureKind.PROXY_ADDRESS, "", //$NON-NLS-1$
                "The proxy host contains the character @", null); //$NON-NLS-1$
        }
        return route;
    }

    Trust loadTrust() throws IOException
    {
        return Trust.of(certificateFile.get(), system.get());
    }

    Trust.Stamp certificateStamp()
    {
        return Trust.Stamp.of(certificateFile.get());
    }

    /** Answers only the proxy, and only once: a wrong password repeated many times could lock the account. */
    private static final class ProxyAuthenticator extends Authenticator
    {
        private final ProxyRoute route;

        private boolean asked;

        ProxyAuthenticator(ProxyRoute route)
        {
            this.route = route;
        }

        @Override
        protected PasswordAuthentication getPasswordAuthentication()
        {
            if (asked || !route.isHttp() || !route.hasCredentials() || getRequestorType() != RequestorType.PROXY
                || !route.host().equalsIgnoreCase(getRequestingHost()) || route.port() != getRequestingPort())
            {
                return null;
            }
            asked = true;
            return new PasswordAuthentication(route.user(), route.password().toCharArray());
        }
    }
}
