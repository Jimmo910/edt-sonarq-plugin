/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IPreferencesService;
import org.osgi.service.prefs.BackingStoreException;

import ru.jimmo.edt.sonarq.core.binding.BindingFinder;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClients;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.localanalysis.BslServerInstaller;
import ru.jimmo.edt.sonarq.core.localanalysis.LocalIssueProvider;
import ru.jimmo.edt.sonarq.core.model.IssueQuery;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.serverdata.ServerDataCache;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.markers.FileText;
import ru.jimmo.edt.sonarq.ui.settings.BindingResolution;
import ru.jimmo.edt.sonarq.ui.settings.LocalCheckFactory;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingResolver;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;
import ru.jimmo.edt.sonarq.ui.settings.SecureTokenStore;
import ru.jimmo.edt.sonarq.ui.settings.ServerlessWork;
import ru.jimmo.edt.sonarq.ui.settings.SonarConnectionFactory;

/** An open project of the workspace with the settings of the plug-in. */
final class WorkspaceHost implements SessionHost, ServerAccess
{
    private final IProject project;

    private final Path folder;

    private final ServerCaches caches;

    private final CheckStore checks;

    private final ProjectBindingStore bindings = new ProjectBindingStore();

    /**
     * @param project the open project, not {@code null}
     * @param folder its folder, not {@code null}
     * @param caches the caches of all servers, not {@code null}
     * @param checks the kept checks of all projects, not {@code null}
     */
    WorkspaceHost(IProject project, Path folder, ServerCaches caches, CheckStore checks)
    {
        this.project = project;
        this.folder = folder;
        this.caches = caches;
        this.checks = checks;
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
        long period = 0;
        if (service.getBoolean(id, PreferenceConstants.PREF_AUTO_SYNC, true, null))
        {
            period = TimeUnit.MINUTES.toMillis(Math.max(1, service.getInt(id,
                PreferenceConstants.PREF_AUTO_SYNC_MINUTES, PreferenceConstants.DEFAULT_AUTO_SYNC_MINUTES, null)));
        }
        String executable = service.getString(id, PreferenceConstants.PREF_BSL_LS_PATH, "", null).trim(); //$NON-NLS-1$
        return new SessionSettings(new SonarConnectionFactory().baseUrl().orElse(null),
            new ServerlessWork().isFor(name()),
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

    @Override
    public void storeWithoutServer(boolean withoutServer)
    {
        new ServerlessWork().choose(name(), withoutServer);
    }

    @Override
    public ProjectCheck checkWholeProject(Runnable starting, IProgressMonitor monitor) throws SonarServerException
    {
        CheckConditions before = knownConditions();
        ProjectBinding scope = bindings.loadExplicit(project);
        AtomicReference<String> used = new AtomicReference<>();
        AtomicReference<CheckConditions> atStart = new AtomicReference<>();
        IssueSnapshot found = new LocalCheckFactory().create(name(), folder, scope, stateFolder())
            .fetchIssues(new IssueQuery(name(), null), executable ->
            {
                used.set(knownEngine(executable));
                starting.run();
                atStart.set(knownConditions());
            }, monitor);
        return new ProjectCheck(found, !scope.baseBranch().isBlank() || !scope.subsystems().isEmpty(),
            CheckConditions.ofCheck(before, atStart.get(), used.get(), knownConditions()));
    }

    private static Path stateFolder()
    {
        return Path.of(SonarqPlugin.getInstance().getStateLocation().toOSString());
    }

    /** Gives {@code null} instead of a failure, which must not stop a check. */
    private CheckConditions knownConditions()
    {
        try
        {
            return checkConditions();
        }
        catch (IOException e)
        {
            Platform.getLog(WorkspaceHost.class).warn("The result of the check will not be kept", e); //$NON-NLS-1$
            return null;
        }
    }

    private static String knownEngine(Path executable)
    {
        try
        {
            return engine(executable);
        }
        catch (IOException e)
        {
            Platform.getLog(WorkspaceHost.class).warn("The result of the check will not be kept", e); //$NON-NLS-1$
            return null;
        }
    }

    @Override
    public CheckConditions checkConditions() throws IOException
    {
        SessionSettings settings = settings();
        ProjectBinding scope = bindings.loadExplicit(project);
        String rules = List.of(new TreeSet<>(settings.disabledRules()), new TreeSet<>(scope.subsystems()),
            scope.baseBranch().trim(), LocalIssueProvider.projectConfiguration(folder)).toString();
        Path executable = settings.executable();
        String engine = executable != null ? engine(executable)
            : BslServerInstaller.installedVersion(stateFolder()).orElse(""); //$NON-NLS-1$
        return new CheckConditions(engine, rules);
    }

    /** Identifies an engine: a downloaded one by its version, empty when there is no such file. */
    private static String engine(Path executable) throws IOException
    {
        Optional<String> version = BslServerInstaller.versionOf(stateFolder(), executable);
        if (version.isPresent())
        {
            return version.get();
        }
        // It does not tell its version without being started.
        return Files.isRegularFile(executable)
            ? List.of(executable, Files.size(executable), Files.getLastModifiedTime(executable)).toString()
            : ""; //$NON-NLS-1$
    }

    @Override
    public CheckStore checks()
    {
        return checks;
    }

    @Override
    public ProjectBinding storedBinding(String serverUrl)
    {
        return bindings.load(project, serverUrl);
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
    public Object revision()
    {
        IPreferencesService service = Platform.getPreferencesService();
        return List.of(SecureTokenStore.tokenChanges(),
            service.getInt(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_TIMEOUT_SECONDS,
                PreferenceConstants.DEFAULT_TIMEOUT_SECONDS, null),
            service.getString(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_CERTIFICATE_FILE, "", //$NON-NLS-1$
                null).trim());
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
