/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui;

import org.eclipse.core.net.proxy.IProxyService;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.ui.plugin.AbstractUIPlugin;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;

import ru.jimmo.edt.sonarq.core.client.SonarHttpClients;
import ru.jimmo.edt.sonarq.core.net.Network;
import ru.jimmo.edt.sonarq.ui.settings.EclipseProxySettings;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceMigration;

/**
 * The plug-in activator: holds the shared instance and the plug-in id.
 */
public class SonarqPlugin extends AbstractUIPlugin
{
    /** The plug-in id (equals the bundle symbolic name). */
    public static final String PLUGIN_ID = "ru.jimmo.edt.sonarq.ui"; //$NON-NLS-1$

    private static SonarqPlugin instance;

    private EclipseProxySettings proxySettings;

    /**
     * Returns the shared plug-in instance.
     *
     * @return the shared instance, or {@code null} before activation
     */
    public static SonarqPlugin getInstance()
    {
        return instance;
    }

    @Override
    public void start(BundleContext context) throws Exception
    {
        super.start(context);
        instance = this;
        PreferenceMigration.migrate(InstanceScope.INSTANCE.getNode(PLUGIN_ID));
        proxySettings = new EclipseProxySettings(() -> proxyService(context));
        Network.use(new Network(proxySettings, SonarqPlugin::certificateFile));
    }

    private static IProxyService proxyService(BundleContext context)
    {
        ServiceReference<IProxyService> reference = context.getServiceReference(IProxyService.class);
        return reference == null ? null : context.getService(reference);
    }

    private static String certificateFile()
    {
        return Platform.getPreferencesService()
            .getString(PLUGIN_ID, PreferenceConstants.PREF_CERTIFICATE_FILE, "", null).trim(); //$NON-NLS-1$
    }

    @Override
    public void stop(BundleContext context) throws Exception
    {
        SonarqStartup.shutdown();
        // Releases the shared server client's selector thread, so a dynamic update or uninstall of this
        // bundle leaves no thread bound to its old class loader.
        SonarHttpClients.closeAll();
        Network.use(Network.direct());
        proxySettings.dispose();
        instance = null;
        super.stop(context);
    }
}
