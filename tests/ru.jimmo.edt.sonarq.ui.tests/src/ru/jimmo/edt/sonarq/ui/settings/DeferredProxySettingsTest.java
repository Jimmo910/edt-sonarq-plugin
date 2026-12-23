/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.osgi.framework.BundleContext;

import ru.jimmo.edt.sonarq.core.net.ProxyRoute;

/** Tests for {@link DeferredProxySettings}. */
public class DeferredProxySettingsTest
{
    private final List<String> calls = new ArrayList<>();

    /** A context without services. */
    private final BundleContext context =
        (BundleContext)Proxy.newProxyInstance(DeferredProxySettingsTest.class.getClassLoader(),
            new Class<?>[] { BundleContext.class }, (_, method, _) ->
            {
                calls.add(method.getName());
                return null;
            });

    @Test
    public void theServiceIsNotLookedForBeforeTheFirstRequest()
    {
        DeferredProxySettings settings = new DeferredProxySettings(context);
        assertTrue(calls.isEmpty());
        assertEquals(ProxyRoute.DIRECT, settings.routeFor(URI.create("http://one.example.com")));
        assertEquals(List.of("getServiceReference"), calls);
        settings.dispose();
    }

    @Test
    public void afterTheEndTheServiceIsNotLookedForAnyMore()
    {
        DeferredProxySettings settings = new DeferredProxySettings(context);
        settings.dispose();
        assertEquals(ProxyRoute.DIRECT, settings.routeFor(URI.create("http://one.example.com")));
        assertTrue(calls.isEmpty());
    }
}
