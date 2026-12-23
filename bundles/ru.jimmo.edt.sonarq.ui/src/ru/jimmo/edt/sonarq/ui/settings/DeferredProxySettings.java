/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import java.net.URI;
import java.util.Objects;

import org.eclipse.core.net.proxy.IProxyService;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;

import ru.jimmo.edt.sonarq.core.net.ProxyRoute;
import ru.jimmo.edt.sonarq.core.net.ProxySettings;

/**
 * The proxy settings of Eclipse, not touched before the first request.
 *
 * <p>The first use of any class of the network bundle of Eclipse starts it. When a proxy has a password, it then opens
 * the secure storage, and in the UI thread it runs an event loop meanwhile. This plug-in is started while its view is
 * being created: the workbench would show the menu of the view before the view exists, and it would stay empty.
 */
public final class DeferredProxySettings implements ProxySettings
{
    private final BundleContext context;

    private EclipseProxySettings settings;

    private boolean disposed;

    /**
     * @param context finds the service when it is needed, not {@code null}
     */
    public DeferredProxySettings(BundleContext context)
    {
        this.context = Objects.requireNonNull(context);
    }

    @Override
    public ProxyRoute routeFor(URI uri)
    {
        return settings().routeFor(uri);
    }

    private EclipseProxySettings settings()
    {
        synchronized (this)
        {
            if (settings != null)
            {
                return settings;
            }
        }
        // Without the lock: this may wait for the UI thread, which may be about to dispose the settings.
        EclipseProxySettings created = new EclipseProxySettings(this::service);
        synchronized (this)
        {
            if (settings == null)
            {
                settings = created;
                if (disposed)
                {
                    settings.dispose();
                }
            }
            return settings;
        }
    }

    private IProxyService service()
    {
        ServiceReference<IProxyService> reference = context.getServiceReference(IProxyService.class);
        return reference == null ? null : context.getService(reference);
    }

    /** Stops listening. */
    public synchronized void dispose()
    {
        disposed = true;
        if (settings != null)
        {
            settings.dispose();
        }
    }
}
