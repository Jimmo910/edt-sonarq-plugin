/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.localanalysis.BslUpdateChannel;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.serverdata.ServerDataCache;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.settings.BindingResolution;

/** A project in a folder without a workspace. */
final class FakeHost implements SessionHost, ServerAccess, AutoCloseable
{
    private final String name;

    private final Path folder;

    private final ServerCaches caches;

    private final SonarHttpClient http;

    private final SonarConnection connection;

    volatile SessionSettings settings;

    volatile ProjectBinding binding = new ProjectBinding(FakeSonar.KEY, "", "");

    /** What a search for the binding gives. */
    volatile BindingResolution found;

    volatile int searches;

    volatile boolean withoutServer;

    /** What a check of the whole project gives, {@code null} for a failure. */
    volatile IssueSnapshot whole;

    volatile int checks;

    FakeHost(String name, Path folder, Path cache, String serverUrl)
    {
        this.name = name;
        this.folder = folder;
        this.caches = new ServerCaches(cache);
        this.connection = SonarConnection.of(serverUrl, "secret-token", 10);
        this.http = new SonarHttpClient(connection);
        this.settings = new SessionSettings(serverUrl, false, true, 0, BslUpdateChannel.FIXED, null, Set.of());
    }

    @Override
    public String name()
    {
        return name;
    }

    @Override
    public Path folder()
    {
        return folder;
    }

    @Override
    public SessionSettings settings()
    {
        SessionSettings now = settings;
        return new SessionSettings(now.serverUrl(), withoutServer, now.liveAnalysis(), now.refreshMillis(),
            now.channel(), now.executable(), now.disabledRules());
    }

    void setLive(boolean live)
    {
        settings = new SessionSettings(settings.serverUrl(), false, live, settings.refreshMillis(),
            settings.channel(), settings.executable(), settings.disabledRules());
    }

    void setRefresh(long millis)
    {
        settings = new SessionSettings(settings.serverUrl(), false, settings.liveAnalysis(), millis,
            settings.channel(), settings.executable(), settings.disabledRules());
    }

    void setServerUrl(String url)
    {
        settings = new SessionSettings(url, false, settings.liveAnalysis(), settings.refreshMillis(),
            settings.channel(), settings.executable(), settings.disabledRules());
    }

    @Override
    public ProjectBinding storedBinding()
    {
        return binding;
    }

    @Override
    public void storeWithoutServer(boolean newValue)
    {
        withoutServer = newValue;
    }

    @Override
    public Optional<String> read(String path)
    {
        try
        {
            Path file = folder.resolve(path);
            return Files.exists(file) ? Optional.of(Files.readString(file)) : Optional.empty();
        }
        catch (IOException e)
        {
            return Optional.empty();
        }
    }

    @Override
    public IssueSnapshot checkWholeProject(IProgressMonitor monitor) throws SonarServerException
    {
        checks++;
        if (whole == null)
        {
            throw new SonarServerException("The engine is broken\nline 2", new IOException());
        }
        return whole;
    }

    @Override
    public ServerAccess server()
    {
        return this;
    }

    @Override
    public Optional<SonarConnection> connection()
    {
        return Optional.of(connection);
    }

    @Override
    public IServerDataClient client(SonarConnection used)
    {
        return new SonarDataClient(http);
    }

    @Override
    public ServerDataCache cache(String serverUrl)
    {
        return caches.of(serverUrl);
    }

    @Override
    public BindingResolution findBinding(SonarConnection used, IProgressMonitor monitor)
    {
        searches++;
        return found;
    }

    @Override
    public ProjectBinding bind(SonarConnection used, String projectKey, String pathPrefix, IProgressMonitor monitor)
    {
        binding = new ProjectBinding(projectKey, "", pathPrefix != null ? pathPrefix : "");
        return binding;
    }

    @Override
    public void close()
    {
        http.close();
    }
}
