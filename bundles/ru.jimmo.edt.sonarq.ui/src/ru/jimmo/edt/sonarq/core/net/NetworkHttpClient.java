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
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.stream.Stream;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/**
 * A client that asks the proxy settings anew for every address and takes over a changed certificate file.
 *
 * <p>The timeout of a request covers all of it: the settings and the certificates, the redirects and the answer up to
 * the end of the body handler. Cancelling a request stops whatever it is doing, and nothing is sent after that.
 *
 * <p>It wraps the client of Java, whose own means do not fit: an {@link Authenticator} would also be asked for the
 * password of the server, and a {@link ProxySelector} has no password to give. The {@code Proxy-Authorization} header
 * is safe instead: Java removes it from what goes to a server directly or through a tunnel.
 */
final class NetworkHttpClient extends HttpClient
{
    private static final String PROXY_AUTHORIZATION = "Proxy-Authorization"; //$NON-NLS-1$

    private static final int PROXY_AUTHENTICATION_REQUIRED = 407;

    /** As in the client of Java. */
    private static final int MAX_REDIRECTS = 4;

    private final Network network;

    private final Duration connectTimeout;

    private final Redirect redirects;

    private final RouteSelector selector = new RouteSelector();

    /** Held while certificates are read, which may be long; {@code this} guards the fields and is held shortly. */
    private final ReentrantLock loading = new ReentrantLock();

    /** The requests without an answer. */
    private final Set<Exchange<?>> active = new HashSet<>();

    /** How many threads prepare requests; one that cannot be interrupted outlives its request. */
    private int workers;

    private Connections current;

    /** Requests may still be running in it, or be about to start. */
    private Connections previous;

    private boolean outdated;

    /** Takes no more requests. */
    private boolean closed;

    /** Sends nothing any more. */
    private boolean stopped;

    NetworkHttpClient(Network network, Duration connectTimeout, Redirect redirects)
    {
        if (!connectTimeout.isPositive())
        {
            // As the client of Java does, but at once and not at the first request.
            throw new IllegalArgumentException("Invalid connect timeout: " + connectTimeout); //$NON-NLS-1$
        }
        this.network = network;
        this.connectTimeout = connectTimeout;
        this.redirects = redirects;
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
        Exchange<T> exchange = new Exchange<>(request.timeout().orElse(null), handler, pushHandler);
        boolean accepted;
        synchronized (this)
        {
            accepted = !closed && active.add(exchange);
        }
        if (accepted)
        {
            exchange.begin(request);
        }
        else
        {
            exchange.completeExceptionally(closedFailure());
        }
        return exchange;
    }

    /**
     * @param requested the requested address, not {@code null}
     * @param status the status of the answer
     * @param headers the headers of the answer, not {@code null}
     * @param followed how many redirects were followed before
     * @return where to go on, or {@code null} when the answer is for the caller
     * @throws IOException if the address of a redirect is missing or malformed
     */
    private URI nextAddress(URI requested, int status, HttpHeaders headers, int followed) throws IOException
    {
        if (redirects == Redirect.NEVER || !Redirects.isRedirect(status))
        {
            return null;
        }
        URI target = Redirects.target(requested, headers.firstValue("Location").orElse(null)); //$NON-NLS-1$
        return Redirects.isAllowed(redirects, requested, target) && followed < MAX_REDIRECTS ? target : null;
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
                outdated |= current != null && used == current.trust;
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

    /**
     * Finds the client for a route, with the current certificates.
     *
     * @param route the way to the server, not {@code null}
     * @param exchange the request that needs it, not {@code null}
     * @return the client, never {@code null}
     * @throws IOException if this client is closed or Java cannot make TLS connections
     * @throws InterruptedException if the request is over
     */
    private Connected connected(ProxyRoute route, Exchange<?> exchange) throws IOException, InterruptedException
    {
        loading.lockInterruptibly();
        try
        {
            Trust.Stamp stamp = network.certificateStamp();
            synchronized (this)
            {
                checkRunning();
                if (current != null && !outdated && current.trust.stamp().equals(stamp))
                {
                    return new Connected(current.client(route), current.trust);
                }
            }
            Trust loaded = network.loadTrust();
            if (exchange.isDone())
            {
                // The interrupted reading may have missed some of the certificates.
                throw new CancellationException();
            }
            Connections unused;
            Connected connected;
            synchronized (this)
            {
                checkRunning();
                unused = previous;
                previous = current;
                current = new Connections(loaded);
                outdated = false;
                connected = new Connected(current.client(route), loaded);
            }
            if (unused != null)
            {
                unused.started().forEach(HttpClient::shutdown);
            }
            return connected;
        }
        finally
        {
            loading.unlock();
        }
    }

    private void checkRunning() throws IOException
    {
        if (stopped)
        {
            throw closedFailure();
        }
    }

    private static IOException closedFailure()
    {
        return new IOException("The client is closed"); //$NON-NLS-1$
    }

    /** A silent proxy has to be noticed before the time for the whole request is over, or the server gets the blame. */
    Duration connectTimeout(ProxyRoute route)
    {
        return route.isHttp() ? connectTimeout.multipliedBy(3).dividedBy(4) : connectTimeout;
    }

    @Override
    public synchronized void shutdown()
    {
        closed = true;
        settle();
    }

    @Override
    public void shutdownNow()
    {
        List<Exchange<?>> unfinished;
        List<HttpClient> clients;
        synchronized (this)
        {
            closed = true;
            stopped = true;
            unfinished = List.copyOf(active);
            clients = clients();
        }
        unfinished.forEach(exchange -> exchange.completeExceptionally(closedFailure()));
        clients.forEach(HttpClient::shutdownNow);
        synchronized (this)
        {
            settle();
        }
    }

    private synchronized void ended(Exchange<?> exchange)
    {
        active.remove(exchange);
        settle();
    }

    private synchronized void workerStarted()
    {
        workers++;
    }

    private synchronized void workerEnded()
    {
        workers--;
        settle();
    }

    /** Lets the clients of Java end when nobody needs them any more. The caller holds the lock. */
    private void settle()
    {
        if (closed && isIdle())
        {
            clients().forEach(HttpClient::shutdown);
            notifyAll();
        }
    }

    private boolean isIdle()
    {
        return active.isEmpty() && workers == 0;
    }

    private synchronized List<HttpClient> clients()
    {
        List<HttpClient> clients = new ArrayList<>();
        for (Connections connections : new Connections[] { current, previous })
        {
            if (connections != null)
            {
                clients.addAll(connections.started());
            }
        }
        return clients;
    }

    @Override
    public boolean awaitTermination(Duration duration) throws InterruptedException
    {
        long end = System.nanoTime() + duration.toNanos();
        synchronized (this)
        {
            while (!closed || !isIdle())
            {
                long left = end - System.nanoTime();
                if (left <= 0)
                {
                    return false;
                }
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
        }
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
        return closed && isIdle() && clients().stream().allMatch(HttpClient::isTerminated);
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
            if (current != null)
            {
                return current.trust.context();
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

    /** The clients of Java that trust the same certificates. The lock of the outer client guards the fields. */
    private final class Connections
    {
        private final Trust trust;

        private HttpClient direct;

        private HttpClient proxied;

        Connections(Trust trust)
        {
            this.trust = trust;
        }

        /** Java has one connect timeout for all connections of a client, so each kind of route has its own client. */
        HttpClient client(ProxyRoute route)
        {
            if (route.isHttp())
            {
                proxied = proxied != null ? proxied : create(route, selector);
                return proxied;
            }
            direct = direct != null ? direct : create(route, HttpClient.Builder.NO_PROXY);
            return direct;
        }

        private HttpClient create(ProxyRoute route, ProxySelector proxies)
        {
            // Java adds the check of the host name itself, unless an option of the process forbids it.
            SSLParameters checked = trust.context().getDefaultSSLParameters();
            checked.setEndpointIdentificationAlgorithm(HostCheckingSocketFactory.HTTPS);
            return HttpClient.newBuilder().connectTimeout(connectTimeout(route)).followRedirects(Redirect.NEVER)
                .proxy(proxies).sslContext(trust.context()).sslParameters(checked).build();
        }

        List<HttpClient> started()
        {
            return Stream.of(direct, proxied).filter(Objects::nonNull).toList();
        }
    }

    /**
     * A request with its redirects, and the answer the caller waits for. However it ends, by an answer, by a failure,
     * by the timeout or by the caller, the work for it is stopped.
     */
    private final class Exchange<T> extends CompletableFuture<HttpResponse<T>>
    {
        private final long begun = System.nanoTime();

        /** For everything together, {@code null} for no limit. */
        private final Duration timeout;

        private final HttpResponse.BodyHandler<T> handler;

        private final HttpResponse.PushPromiseHandler<T> pushHandler;

        /** Guards the fields below and is held while a request is sent, so that none is sent after the end. */
        private final Object step = new Object();

        /** Prepares the next request, else {@code null}. */
        private Thread worker;

        private CompletableFuture<HttpResponse<T>> running;

        Exchange(Duration timeout, HttpResponse.BodyHandler<T> handler, HttpResponse.PushPromiseHandler<T> pushHandler)
        {
            this.timeout = timeout;
            this.handler = handler;
            this.pushHandler = pushHandler;
        }

        void begin(HttpRequest request)
        {
            whenComplete((_, _) -> release());
            if (timeout != null)
            {
                CompletableFuture<Void> timer =
                    new CompletableFuture<Void>().orTimeout(timeout.toNanos(), TimeUnit.NANOSECONDS);
                timer.whenComplete((_, expired) ->
                {
                    if (expired != null)
                    {
                        // A thread of the system: blocked native calls may occupy all that carry the virtual ones.
                        Thread.ofPlatform().daemon().name("sonarq-timeout") //$NON-NLS-1$
                            .start(() -> completeExceptionally(timeoutFailure()));
                    }
                });
                whenComplete((_, _) -> timer.complete(null));
            }
            prepare(request, null, 0);
        }

        private static HttpTimeoutException timeoutFailure()
        {
            return new HttpTimeoutException("request timed out"); //$NON-NLS-1$
        }

        private void release()
        {
            synchronized (step)
            {
                if (worker != null && worker != Thread.currentThread())
                {
                    worker.interrupt();
                }
                if (running != null && !running.isDone())
                {
                    running.cancel(true);
                }
            }
            ended(this);
        }

        /** Prepares and sends a request in a thread of its own, because the settings may be slow. */
        private void prepare(HttpRequest request, HttpResponse<T> redirect, int followed)
        {
            synchronized (step)
            {
                if (isDone())
                {
                    return;
                }
                workerStarted();
                worker = Thread.ofVirtual().name("sonarq-network").start(() -> //$NON-NLS-1$
                {
                    try
                    {
                        dispatch(request, redirect, followed);
                    }
                    catch (IOException | InterruptedException | RuntimeException | LinkageError e)
                    {
                        completeExceptionally(e);
                    }
                    finally
                    {
                        workerDone();
                    }
                });
            }
        }

        private void workerDone()
        {
            synchronized (step)
            {
                // The answer may have been a redirect, for which another one works already.
                if (worker == Thread.currentThread())
                {
                    worker = null;
                }
            }
            workerEnded();
        }

        private void dispatch(HttpRequest request, HttpResponse<T> redirect, int followed)
            throws IOException, InterruptedException
        {
            ProxyRoute route = network.routeFor(request.uri());
            Connected connected = connected(route, this);
            Proxy proxy = route.proxy();
            HttpRequest prepared = withCredentials(request, route);
            HttpResponse.BodyHandler<T> reader = info -> leadsOn(request.uri(), info, followed)
                ? HttpResponse.BodySubscribers.<T>replacing(null) : handler.apply(info);
            CompletableFuture<HttpResponse<T>> started;
            synchronized (step)
            {
                if (isDone())
                {
                    return;
                }
                if (timeout != null && System.nanoTime() - begun >= timeout.toNanos())
                {
                    throw timeoutFailure();
                }
                started = selector.using(proxy,
                    () -> connected.client().sendAsync(prepared, reader, pushHandler));
                running = started;
            }
            started.whenComplete((response, failure) ->
            {
                try
                {
                    if (failure != null)
                    {
                        completeExceptionally(explain(failure, route, connected.trust()));
                    }
                    else
                    {
                        answered(request, route, redirect == null ? response
                            : new FollowedResponse<>(response, redirect), followed);
                    }
                }
                catch (IOException | RuntimeException e)
                {
                    completeExceptionally(e);
                }
            });
        }

        /** The body of a redirect is not for the caller. */
        private boolean leadsOn(URI requested, HttpResponse.ResponseInfo info, int followed)
        {
            try
            {
                return nextAddress(requested, info.statusCode(), info.headers(), followed) != null;
            }
            catch (IOException e)
            {
                // It is reported when the answer is complete.
                return true;
            }
        }

        private void answered(HttpRequest request, ProxyRoute route, HttpResponse<T> response, int followed)
            throws IOException
        {
            if (route.isHttp() && response.statusCode() == PROXY_AUTHENTICATION_REQUIRED)
            {
                discard(response.body());
                throw Failures.authentication(route,
                    "https".equalsIgnoreCase(request.uri().getScheme()), //$NON-NLS-1$
                    response.headers().allValues("Proxy-Authenticate"), true, null); //$NON-NLS-1$
            }
            URI target = nextAddress(request.uri(), response.statusCode(), response.headers(), followed);
            if (target != null)
            {
                prepare(Redirects.follow(request, response.statusCode(), target), response, followed + 1);
            }
            else if (!complete(response))
            {
                discard(response.body());
            }
        }
    }

    /**
     * Gives the client of Java the proxy that was chosen for a request together with its password. The client asks in
     * the thread that sends the request.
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
