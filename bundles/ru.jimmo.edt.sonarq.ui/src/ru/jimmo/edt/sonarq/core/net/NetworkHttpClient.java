/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/**
 * A client that asks the proxy settings anew for every request and takes over a changed certificate file.
 *
 * <p>It wraps the client of Java, whose own means do not fit: an {@link Authenticator} would also be asked for the
 * password of the server, and a {@link ProxySelector} has no password to give. The {@code Proxy-Authorization} header
 * is safe instead: Java removes it from what goes to a server directly or through a tunnel.
 */
final class NetworkHttpClient extends HttpClient
{
    private static final String PROXY_AUTHORIZATION = "Proxy-Authorization"; //$NON-NLS-1$

    private static final int PROXY_AUTHENTICATION_REQUIRED = 407;

    private final Network network;

    private final Duration connectTimeout;

    private final Redirect redirects;

    private final HttpClient.Builder builder;

    private final RouteSelector selector = new RouteSelector();

    /** Held while certificates are read, which may be long; {@code this} guards the fields and is held shortly. */
    private final Object loading = new Object();

    private HttpClient delegate;

    /** Requests may still be running in it, or be about to start. */
    private HttpClient previous;

    private Trust trust;

    private boolean outdated;

    private boolean closed;

    NetworkHttpClient(Network network, Duration connectTimeout, Redirect redirects)
    {
        this.network = network;
        this.connectTimeout = connectTimeout;
        this.redirects = redirects;
        this.builder =
            HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(redirects).proxy(selector);
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler)
        throws IOException, InterruptedException
    {
        CompletableFuture<HttpResponse<T>> exchange = sendAsync(request, handler);
        try
        {
            return exchange.get();
        }
        catch (InterruptedException e)
        {
            exchange.cancel(true);
            throw e;
        }
        catch (ExecutionException e)
        {
            if (e.getCause() instanceof IOException failure)
            {
                throw failure;
            }
            if (e.getCause() instanceof RuntimeException failure)
            {
                throw failure;
            }
            throw new IOException(e.getCause());
        }
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler)
    {
        return sendAsync(request, handler, null);
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler,
        HttpResponse.PushPromiseHandler<T> pushHandler)
    {
        Exchange<T> exchange = new Exchange<>();
        Thread.ofVirtual().name("sonarq-network").start(() -> //$NON-NLS-1$
        {
            try
            {
                start(exchange, request, handler, pushHandler);
            }
            catch (IOException | RuntimeException | LinkageError e)
            {
                exchange.completeExceptionally(e);
            }
        });
        return exchange;
    }

    private <T> void start(Exchange<T> exchange, HttpRequest request, HttpResponse.BodyHandler<T> handler,
        HttpResponse.PushPromiseHandler<T> pushHandler) throws IOException
    {
        ProxyRoute route = network.routeFor(request.uri());
        Connected connected = connected();
        if (exchange.isDone())
        {
            return;
        }
        CompletableFuture<HttpResponse<T>> running = selector.using(route.proxy(),
            () -> connected.client().sendAsync(withCredentials(request, route), handler, pushHandler));
        exchange.follow(running);
        running.whenComplete((response, failure) ->
        {
            if (failure != null)
            {
                exchange.completeExceptionally(explain(failure, route, connected.trust()));
            }
            else if (route.isHttp() && response.statusCode() == PROXY_AUTHENTICATION_REQUIRED)
            {
                discard(response.body());
                exchange.completeExceptionally(Failures.authentication(route,
                    "https".equalsIgnoreCase(request.uri().getScheme()), //$NON-NLS-1$
                    response.headers().allValues("Proxy-Authenticate"), true, null)); //$NON-NLS-1$
            }
            else
            {
                exchange.complete(response);
            }
        });
    }

    private static HttpRequest withCredentials(HttpRequest request, ProxyRoute route)
    {
        if (!route.isHttp() || !route.hasCredentials())
        {
            return request;
        }
        return HttpRequest.newBuilder(request, (name, _) -> !PROXY_AUTHORIZATION.equalsIgnoreCase(name))
            .header(PROXY_AUTHORIZATION, route.authorization()).build();
    }

    private Throwable explain(Throwable failure, ProxyRoute route, Trust used)
    {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause()
            : failure;
        if (Failures.find(cause, CertificateProblem.class) != null)
        {
            // The missing certificate may be installed in the system meanwhile.
            synchronized (this)
            {
                outdated |= used == trust;
            }
        }
        return Failures.explain(cause, route, used);
    }

    /** A body that is read later keeps its connection until it is closed. */
    private static void discard(Object body)
    {
        if (body instanceof AutoCloseable stream)
        {
            try
            {
                stream.close();
            }
            catch (Exception e)
            {
                // The answer is not needed.
            }
        }
    }

    private Connected connected() throws IOException
    {
        synchronized (loading)
        {
            Trust.Stamp stamp = network.certificateStamp();
            synchronized (this)
            {
                checkOpen();
                if (delegate != null && !outdated && trust.stamp().equals(stamp))
                {
                    return new Connected(delegate, trust);
                }
            }
            Trust loaded = network.loadTrust();
            HttpClient created = builder.sslContext(loaded.context()).build();
            HttpClient unused;
            synchronized (this)
            {
                if (closed)
                {
                    created.shutdownNow();
                }
                checkOpen();
                unused = previous;
                previous = delegate;
                delegate = created;
                trust = loaded;
                outdated = false;
            }
            if (unused != null)
            {
                unused.shutdown();
            }
            return new Connected(created, loaded);
        }
    }

    private void checkOpen() throws IOException
    {
        if (closed)
        {
            throw new IOException("The client is closed"); //$NON-NLS-1$
        }
    }

    @Override
    public void shutdown()
    {
        for (HttpClient client : end())
        {
            client.shutdown();
        }
    }

    @Override
    public void shutdownNow()
    {
        for (HttpClient client : end())
        {
            client.shutdownNow();
        }
    }

    private synchronized List<HttpClient> end()
    {
        closed = true;
        return clients();
    }

    private synchronized List<HttpClient> clients()
    {
        return delegate == null ? List.of() : previous == null ? List.of(delegate) : List.of(delegate, previous);
    }

    @Override
    public boolean awaitTermination(Duration duration) throws InterruptedException
    {
        long end = System.nanoTime() + duration.toNanos();
        for (HttpClient client : clients())
        {
            if (!client.awaitTermination(Duration.ofNanos(Math.max(1, end - System.nanoTime()))))
            {
                return false;
            }
        }
        return isTerminated();
    }

    @Override
    public synchronized boolean isTerminated()
    {
        return closed && clients().stream().allMatch(HttpClient::isTerminated);
    }

    @Override
    public void close()
    {
        shutdown();
        for (HttpClient client : clients())
        {
            client.close();
        }
    }

    @Override
    public Optional<CookieHandler> cookieHandler()
    {
        return Optional.empty();
    }

    @Override
    public Optional<Duration> connectTimeout()
    {
        return Optional.of(connectTimeout);
    }

    @Override
    public Redirect followRedirects()
    {
        return redirects;
    }

    @Override
    public Optional<ProxySelector> proxy()
    {
        return Optional.of(selector);
    }

    /** The one in use, or the default one of Java before the first request. */
    @Override
    public SSLContext sslContext()
    {
        synchronized (this)
        {
            if (trust != null)
            {
                return trust.context();
            }
        }
        try
        {
            return SSLContext.getDefault();
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public SSLParameters sslParameters()
    {
        return sslContext().getDefaultSSLParameters();
    }

    @Override
    public Optional<Authenticator> authenticator()
    {
        return Optional.empty();
    }

    @Override
    public Version version()
    {
        return Version.HTTP_2;
    }

    @Override
    public Optional<Executor> executor()
    {
        return Optional.empty();
    }

    /**
     * What a request needs.
     *
     * @param client the client of Java, not {@code null}
     * @param trust the certificates it trusts, not {@code null}
     */
    private record Connected(HttpClient client, Trust trust)
    {
    }

    /** The answer the caller waits for. Cancelling it aborts the request, as with the client of Java. */
    private static final class Exchange<T> extends CompletableFuture<HttpResponse<T>>
    {
        private volatile CompletableFuture<HttpResponse<T>> running;

        void follow(CompletableFuture<HttpResponse<T>> started)
        {
            running = started;
            if (isCancelled())
            {
                started.cancel(true);
            }
        }

        @Override
        public boolean cancel(boolean mayInterrupt)
        {
            boolean cancelled = super.cancel(mayInterrupt);
            CompletableFuture<HttpResponse<T>> started = running;
            if (started != null)
            {
                started.cancel(mayInterrupt);
            }
            return cancelled;
        }
    }

    /**
     * Gives the client of Java the proxy that was chosen for a request together with its password. The client asks in
     * the thread that sends the request; a redirect keeps the proxy.
     */
    private static final class RouteSelector extends ProxySelector
    {
        private final ThreadLocal<Proxy> chosen = new ThreadLocal<>();

        <R> R using(Proxy proxy, Supplier<R> work)
        {
            chosen.set(proxy);
            try
            {
                return work.get();
            }
            finally
            {
                chosen.remove();
            }
        }

        @Override
        public List<Proxy> select(URI uri)
        {
            Proxy proxy = chosen.get();
            if (proxy == null)
            {
                throw new IllegalStateException("No proxy was chosen for the request"); //$NON-NLS-1$
            }
            return List.of(proxy);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException failure)
        {
            // The request fails with it.
        }
    }
}
