/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.core.net.proxy.IProxyData;
import org.eclipse.core.net.proxy.IProxyService;
import org.junit.Test;
import org.osgi.framework.BundleContext;
import org.osgi.framework.FrameworkUtil;

import ru.jimmo.edt.sonarq.core.net.ProxyRoute;

/** Tests for {@link EclipseProxySettings}, with the service of Eclipse and with an imitation of it. */
public class EclipseProxySettingsTest
{
    private static final URI SERVER = URI.create("https://sonar.example.com/api");

    /** An object that answers the named methods and returns nothing from the others. */
    private static <T> T answering(Class<T> type, Map<String, Object> answers, AtomicInteger calls)
    {
        return type.cast(Proxy.newProxyInstance(EclipseProxySettingsTest.class.getClassLoader(),
            new Class<?>[] { type }, (_, method, _) ->
            {
                if (method.getName().equals("select"))
                {
                    calls.incrementAndGet();
                }
                return answers.getOrDefault(method.getName(), method.getReturnType() == boolean.class ? false : null);
            }));
    }

    private static IProxyService withoutAProxy(AtomicInteger calls)
    {
        return answering(IProxyService.class,
            Map.of("select", new IProxyData[0], "getProxyDataForHost", new IProxyData[0]), calls);
    }

    private static IProxyData data(Map<String, Object> answers)
    {
        return answering(IProxyData.class, answers, new AtomicInteger());
    }

    @Test
    public void theUserAndThePasswordAreTakenOver()
    {
        AtomicInteger calls = new AtomicInteger();
        IProxyData proxy = data(Map.of("getType", IProxyData.HTTPS_PROXY_TYPE, "getHost", "proxy.example.com",
            "getPort", 3128, "getUserId", "user", "getPassword", "secret"));
        IProxyService service =
            answering(IProxyService.class, Map.of("select", new IProxyData[] { proxy }), calls);
        EclipseProxySettings settings = new EclipseProxySettings(() -> service);
        ProxyRoute expected = new ProxyRoute(ProxyRoute.Type.HTTP, "proxy.example.com", 3128, "user", "secret");
        assertEquals(expected, settings.routeFor(SERVER));
        assertEquals(expected, settings.routeFor(SERVER));
        assertEquals("the service may be slow", 1, calls.get());
    }

    /** Waiting for the master password ends with an interruption, and the answer then has no password. */
    @Test
    public void anAnswerToAnInterruptedThreadIsNotKept()
    {
        AtomicInteger calls = new AtomicInteger();
        IProxyService service = withoutAProxy(calls);
        EclipseProxySettings settings = new EclipseProxySettings(() ->
        {
            // Asked for once, before the first question.
            Thread.currentThread().interrupt();
            return service;
        });
        try
        {
            settings.routeFor(SERVER);
        }
        finally
        {
            Thread.interrupted();
        }
        settings.routeFor(SERVER);
        assertEquals(2, calls.get());
    }

    @Test
    public void onlyWithoutTheServiceTheWayIsDirect()
    {
        assertEquals(ProxyRoute.DIRECT, new EclipseProxySettings(() -> null).routeFor(SERVER));
        AtomicBoolean broken = new AtomicBoolean(true);
        IProxyService service = withoutAProxy(new AtomicInteger());
        EclipseProxySettings settings = new EclipseProxySettings(() ->
        {
            if (broken.get())
            {
                throw new IllegalStateException("broken");
            }
            return service;
        });
        assertThrows(IllegalStateException.class, () -> settings.routeFor(SERVER));
        broken.set(false);
        assertEquals("a failure is not kept", ProxyRoute.DIRECT, settings.routeFor(SERVER));
    }

    @Test(timeout = 20_000)
    public void aCancelledRequestDoesNotWaitForASlowAnswer() throws Exception
    {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        EclipseProxySettings settings = new EclipseProxySettings(() ->
        {
            asked.countDown();
            try
            {
                answer.await();
            }
            catch (InterruptedException e)
            {
                throw new IllegalStateException(e);
            }
            return null;
        });
        Thread slow = Thread.ofVirtual().start(() -> settings.routeFor(SERVER));
        try
        {
            asked.await();
            Thread.currentThread().interrupt();
            assertThrows(CancellationException.class, () -> settings.routeFor(SERVER));
            assertTrue("the interruption is passed on", Thread.interrupted());
        }
        finally
        {
            answer.countDown();
            slow.join();
        }
    }

    private static void set(IProxyService service, String type, String host, int port) throws Exception
    {
        IProxyData data = service.getProxyData(type);
        data.setHost(host);
        data.setPort(port);
        service.setProxyData(new IProxyData[] { data });
    }

    /** Manual settings, the bypass list, both schemes, SOCKS, and every change without a new object. */
    @Test
    public void theServiceOfEclipseIsFollowed() throws Exception
    {
        BundleContext context = FrameworkUtil.getBundle(EclipseProxySettings.class).getBundleContext();
        IProxyService service = context.getService(context.getServiceReference(IProxyService.class));
        boolean enabled = service.isProxiesEnabled();
        boolean system = service.isSystemProxiesEnabled();
        String[] bypassed = service.getNonProxiedHosts();
        EclipseProxySettings settings = new EclipseProxySettings(() -> service);
        try
        {
            service.setSystemProxiesEnabled(false);
            service.setProxiesEnabled(true);
            assertEquals(ProxyRoute.DIRECT, settings.routeFor(SERVER));
            set(service, IProxyData.HTTPS_PROXY_TYPE, "secure.example.com", 3128);
            set(service, IProxyData.HTTP_PROXY_TYPE, "plain.example.com", 8080);
            assertEquals("secure.example.com", settings.routeFor(SERVER).host());
            assertEquals(8080, settings.routeFor(URI.create("http://sonar.example.com")).port());
            service.setNonProxiedHosts(new String[] { "*.example.com" });
            assertEquals(ProxyRoute.DIRECT, settings.routeFor(SERVER));
            assertEquals("secure.example.com", settings.routeFor(URI.create("https://sonar.example.org")).host());
            service.setNonProxiedHosts(bypassed);
            set(service, IProxyData.HTTPS_PROXY_TYPE, null, -1);
            set(service, IProxyData.SOCKS_PROXY_TYPE, "socks.example.com", 1080);
            assertEquals(ProxyRoute.Type.SOCKS, settings.routeFor(SERVER).type());
            service.setProxiesEnabled(false);
            assertEquals(ProxyRoute.DIRECT, settings.routeFor(SERVER));
        }
        finally
        {
            settings.dispose();
            for (String type : new String[] { IProxyData.HTTP_PROXY_TYPE, IProxyData.HTTPS_PROXY_TYPE,
                IProxyData.SOCKS_PROXY_TYPE })
            {
                set(service, type, null, -1);
            }
            service.setNonProxiedHosts(bypassed);
            service.setProxiesEnabled(enabled);
            service.setSystemProxiesEnabled(system);
        }
        assertNull(service.getProxyData(IProxyData.HTTPS_PROXY_TYPE).getHost());
    }
}
