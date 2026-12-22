/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import java.net.URI;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.eclipse.core.net.proxy.IProxyChangeListener;
import org.eclipse.core.net.proxy.IProxyData;
import org.eclipse.core.net.proxy.IProxyService;
import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.net.ProxyRoute;
import ru.jimmo.edt.sonarq.core.net.ProxySettings;

/**
 * The proxy settings of Eclipse: General, Network Connections.
 *
 * <p>The service may ask the operating system or open the secure storage, so an answer is kept for a short time. A
 * change made in Eclipse is known at once, one made in the operating system when that time is over.
 */
public final class EclipseProxySettings implements ProxySettings
{
    private static final long FRESH_NANOS = TimeUnit.SECONDS.toNanos(30);

    private static final int DEFAULT_PORT = 80;

    private final Supplier<IProxyService> services;

    private final IProxyChangeListener listener = _ -> forget();

    /** Held while the service is asked. */
    private final ReentrantLock asking = new ReentrantLock();

    /** Replaced as a whole by a change, so that an answer that is on its way does not get into the new one. */
    private volatile Map<String, Answer> answers = new ConcurrentHashMap<>();

    private IProxyService service;

    private boolean disposed;

    /**
     * @param services finds the service when it is needed, may return {@code null}, not {@code null}
     */
    public EclipseProxySettings(Supplier<IProxyService> services)
    {
        this.services = Objects.requireNonNull(services);
    }

    @Override
    public ProxyRoute routeFor(URI uri)
    {
        String key = uri.getScheme() + "://" + uri.getHost(); //$NON-NLS-1$
        ProxyRoute known = known(key);
        if (known != null)
        {
            return known;
        }
        try
        {
            // A cancelled request must not stay in the queue behind a slow answer.
            asking.lockInterruptibly();
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        }
        try
        {
            // Parallel requests wait for the first one instead of asking for the master password once more.
            known = known(key);
            if (known != null)
            {
                return known;
            }
            Map<String, Answer> asked = answers;
            ProxyRoute route = ask(uri);
            if (!Thread.currentThread().isInterrupted())
            {
                // An interrupted question may have been answered without the password.
                asked.put(key, new Answer(route, System.nanoTime()));
            }
            return route;
        }
        finally
        {
            asking.unlock();
        }
    }

    private ProxyRoute known(String key)
    {
        Answer answer = answers.get(key);
        return answer != null && System.nanoTime() - answer.time() < FRESH_NANOS ? answer.route() : null;
    }

    private void forget()
    {
        answers = new ConcurrentHashMap<>();
    }

    /** Without the service there is no proxy; a service that fails says nothing about it. */
    private ProxyRoute ask(URI uri)
    {
        try
        {
            IProxyService proxies = service();
            return proxies == null || uri.getHost() == null ? ProxyRoute.DIRECT : routeOf(proxies, uri);
        }
        catch (RuntimeException | LinkageError e)
        {
            // Only the type: the message may quote an address with a password.
            Platform.getLog(EclipseProxySettings.class)
                .error("Cannot read the proxy settings: " + e.getClass().getName()); //$NON-NLS-1$
            throw e;
        }
    }

    private static ProxyRoute routeOf(IProxyService proxies, URI uri)
    {
        for (IProxyData proxy : proxies.select(uri))
        {
            if (isSet(proxy))
            {
                return routeOf(proxy);
            }
        }
        // With the manual settings the service does not mention a SOCKS proxy for an http or https address.
        if (!proxies.isSystemProxiesEnabled() || !proxies.hasSystemProxies())
        {
            for (IProxyData proxy : proxies.getProxyDataForHost(uri.getHost()))
            {
                if (isSet(proxy) && IProxyData.SOCKS_PROXY_TYPE.equalsIgnoreCase(proxy.getType()))
                {
                    return routeOf(proxy);
                }
            }
        }
        return ProxyRoute.DIRECT;
    }

    private static boolean isSet(IProxyData proxy)
    {
        return proxy != null && proxy.getHost() != null && !proxy.getHost().isBlank();
    }

    private static ProxyRoute routeOf(IProxyData proxy)
    {
        boolean socks = IProxyData.SOCKS_PROXY_TYPE.equalsIgnoreCase(proxy.getType());
        return new ProxyRoute(socks ? ProxyRoute.Type.SOCKS : ProxyRoute.Type.HTTP, proxy.getHost().strip(),
            proxy.getPort() > 0 ? proxy.getPort() : DEFAULT_PORT,
            Objects.requireNonNullElse(proxy.getUserId(), ""), //$NON-NLS-1$
            Objects.requireNonNullElse(proxy.getPassword(), "")); //$NON-NLS-1$
    }

    private IProxyService service()
    {
        synchronized (listener)
        {
            if (service == null && !disposed)
            {
                service = services.get();
                if (service != null)
                {
                    service.addProxyChangeListener(listener);
                }
            }
            return service;
        }
    }

    /** Stops listening. */
    public void dispose()
    {
        synchronized (listener)
        {
            disposed = true;
            if (service != null)
            {
                service.removeProxyChangeListener(listener);
                service = null;
            }
        }
    }

    /**
     * An answer of the service.
     *
     * @param route the answer, not {@code null}
     * @param time when it was given, as {@link System#nanoTime()}
     */
    private record Answer(ProxyRoute route, long time)
    {
    }
}
