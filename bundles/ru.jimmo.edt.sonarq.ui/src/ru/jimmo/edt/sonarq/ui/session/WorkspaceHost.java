/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IPreferencesService;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.osgi.service.prefs.BackingStoreException;
import org.osgi.service.prefs.Preferences;

import ru.jimmo.edt.sonarq.core.binding.BindingFinder;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClients;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.serverdata.ServerDataCache;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.markers.FileText;
import ru.jimmo.edt.sonarq.ui.settings.BindingResolution;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingResolver;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;
import ru.jimmo.edt.sonarq.ui.settings.SonarConnectionFactory;

/** An open project of the workspace with the settings of the plug-in. */
final class WorkspaceHost implements SessionHost, ServerAccess
{
    /** The node with the names of the projects used without a server. */
    private static final String NODE_WITHOUT_SERVER = "withoutServer"; //$NON-NLS-1$

    private final IProject project;

    private final Path folder;

    private final ServerCaches caches;

    private final ProjectBindingStore bindings = new ProjectBindingStore();

    /**
     * @param project the open project, not {@code null}
     * @param folder its folder, not {@code null}
     * @param caches the caches of all servers, not {@code null}
     */
    WorkspaceHost(IProject project, Path folder, ServerCaches caches)
    {
        this.project = project;
        this.folder = folder;
        this.caches = caches;
    }

    @Override
    public String name()
    {
        return project.getName();
    }

    @Override
    public Path folder()
    {
        return folder;
    }

    @Override
    public SessionSettings settings()
    {
        IPreferencesService service = Platform.getPreferencesService();
        String id = SonarqPlugin.PLUGIN_ID;
        boolean localMode = PreferenceConstants.MODE_LOCAL.equals(
            service.getString(id, PreferenceConstants.PREF_MODE, PreferenceConstants.MODE_SERVER, null));
        long period = 0;
        if (service.getBoolean(id, PreferenceConstants.PREF_AUTO_SYNC, false, null))
        {
            period = TimeUnit.MINUTES.toMillis(Math.max(1, service.getInt(id,
                PreferenceConstants.PREF_AUTO_SYNC_MINUTES, PreferenceConstants.DEFAULT_AUTO_SYNC_MINUTES, null)));
        }
        String executable = service.getString(id, PreferenceConstants.PREF_BSL_LS_PATH, "", null).trim(); //$NON-NLS-1$
        return new SessionSettings(new SonarConnectionFactory().baseUrl().orElse(null),
            localMode || withoutServer().getBoolean(name(), false),
            service.getBoolean(id, PreferenceConstants.PREF_LIVE_ANALYSIS, true, null), period,
            PreferenceConstants.channelFromPreference(service.getString(id,
                PreferenceConstants.PREF_BSL_LS_UPDATE_CHANNEL, PreferenceConstants.DEFAULT_BSL_LS_UPDATE_CHANNEL,
                null)),
            executable.isEmpty() ? null : Path.of(executable),
            names(service.getString(id, PreferenceConstants.PREF_DISABLED_BSL_DIAGNOSTICS, "", null))); //$NON-NLS-1$
    }

    private static Set<String> names(String stored)
    {
        Set<String> names = new HashSet<>();
        for (String name : stored.split(",")) //$NON-NLS-1$
        {
            if (!name.isBlank())
            {
                names.add(name.trim());
            }
        }
        return names;
    }

    private static Preferences withoutServer()
    {
        return InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID).node(NODE_WITHOUT_SERVER);
    }

    @Override
    public void storeWithoutServer(boolean withoutServer)
    {
        Preferences node = withoutServer();
        if (withoutServer)
        {
            node.putBoolean(name(), true);
        }
        else
        {
            node.remove(name());
        }
        try
        {
            node.flush();
        }
        catch (BackingStoreException e)
        {
            // The decision is still good until the next start.
            Platform.getLog(WorkspaceHost.class).error(e.getMessage(), e);
        }
    }

    @Override
    public ProjectBinding storedBinding()
    {
        return bindings.load(project);
    }

    @Override
    public Optional<String> read(String path)
    {
        IFile file = project.getFile(IPath.fromPortableString(path));
        FileText text = file.exists() ? FileText.read(file) : null;
        return Optional.ofNullable(text).map(FileText::text);
    }

    @Override
    public ServerAccess server()
    {
        return this;
    }

    @Override
    public Optional<SonarConnection> connection()
    {
        return new SonarConnectionFactory().create();
    }

    @Override
    public IServerDataClient client(SonarConnection connection)
    {
        return new SonarDataClient(SonarHttpClients.shared(connection));
    }

    @Override
    public ServerDataCache cache(String serverUrl)
    {
        return caches.of(serverUrl);
    }

    @Override
    public BindingResolution findBinding(SonarConnection connection, IProgressMonitor monitor)
        throws SonarServerException
    {
        return new ProjectBindingResolver(connection).resolve(project, monitor);
    }

    @Override
    public ProjectBinding bind(SonarConnection connection, String projectKey, String pathPrefix,
        IProgressMonitor monitor) throws SonarServerException
    {
        String prefix = pathPrefix != null ? pathPrefix : RequestCancellation.callWith(monitor,
            () -> new BindingFinder(SonarHttpClients.shared(connection)).checkPrefix(folder, projectKey)).prefix();
        try
        {
            bindings.saveAutomatic(project, connection.baseUrl(), projectKey, prefix);
        }
        catch (BackingStoreException e)
        {
            // The binding is still good until the next start.
            Platform.getLog(WorkspaceHost.class).error(e.getMessage(), e);
        }
        return bindings.loadExplicit(project).withProject(projectKey, prefix);
    }
}
