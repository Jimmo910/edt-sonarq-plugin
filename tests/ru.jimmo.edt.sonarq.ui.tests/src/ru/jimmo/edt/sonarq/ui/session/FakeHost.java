/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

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

    private final CheckStore checkStore;

    private final Map<SonarConnection, SonarHttpClient> clients = new ConcurrentHashMap<>();

    /** How often each file was read. */
    final Map<String, Integer> reads = new ConcurrentHashMap<>();

    /** The files that exist and cannot be read. */
    final Set<String> unreadable = ConcurrentHashMap.newKeySet();

    /** Run once in the middle of a piece of background work: when a saved text, a text of the server or the settings
     * were read, or before a decision is stored. */
    final AtomicReference<Runnable> afterText = new AtomicReference<>();

    final AtomicReference<Runnable> afterSource = new AtomicReference<>();

    final AtomicReference<Runnable> afterSettings = new AtomicReference<>();

    final AtomicReference<Runnable> beforeStoring = new AtomicReference<>();

    /** Run once on the lane when a piece of work asks for the folder of the project. */
    final AtomicReference<Runnable> onFolder = new AtomicReference<>();

    /** Run once in the middle of a load, when the token was read already. */
    final AtomicReference<Runnable> afterToken = new AtomicReference<>();

    volatile SessionSettings settings;

    /** Another value stands for another token, certificate or timeout. */
    volatile String token = "secret-token";

    volatile ProjectBinding binding = new ProjectBinding(FakeSonar.KEY, "", "");

    /** What a search for the binding gives. */
    volatile BindingResolution found;

    volatile int searches;

    volatile boolean withoutServer;

    /** What a check of the whole project gives, {@code null} for a failure. */
    volatile IssueSnapshot whole;

    /** Whether the settings of the project limit the check. */
    volatile boolean limited;

    volatile int checks;

    /** The monitor of the last check. */
    volatile IProgressMonitor checkMonitor;

    volatile CheckConditions conditions = new CheckConditions("1.0", "all");

    /** Run once when the conditions of a check are read, for example at the beginning of the search for a kept one. */
    final AtomicReference<Runnable> onConditions = new AtomicReference<>();

    /** Run once during a check: while the engine is installed, and while the analyzer works. */
    final AtomicReference<Runnable> duringInstallation = new AtomicReference<>();

    final AtomicReference<Runnable> duringCheck = new AtomicReference<>();

    FakeHost(String name, Path folder, Path cache, String serverUrl)
    {
        this.name = name;
        this.folder = folder;
        this.caches = new ServerCaches(cache);
        this.checkStore = new CheckStore(cache.resolve("checks"));
        this.settings = new SessionSettings(serverUrl, false, true, 0, BslUpdateChannel.FIXED, null, Set.of());
    }

    private static void runOnce(AtomicReference<Runnable> hook)
    {
        Runnable task = hook.getAndSet(null);
        if (task != null)
        {
            task.run();
        }
    }

    @Override
    public String name()
    {
        return name;
    }

    @Override
    public Path folder()
    {
        runOnce(onFolder);
        return folder;
    }

    @Override
    public SessionSettings settings()
    {
        SessionSettings now = settings;
        SessionSettings read = new SessionSettings(now.serverUrl(), withoutServer, now.liveAnalysis(),
            now.refreshMillis(), now.channel(), now.executable(), now.disabledRules());
        runOnce(afterSettings);
        return read;
    }

    void setLive(boolean live)
    {
        settings = new SessionSettings(settings.serverUrl(), false, live, settings.refreshMillis(),
            settings.channel(), settings.executable(), settings.disabledRules());
    }

    void setExecutable(Path executable)
    {
        settings = new SessionSettings(settings.serverUrl(), false, settings.liveAnalysis(), settings.refreshMillis(),
            settings.channel(), executable, settings.disabledRules());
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
    public ProjectBinding storedBinding(String serverUrl)
    {
        return binding;
    }

    @Override
    public void storeWithoutServer(boolean newValue)
    {
        runOnce(beforeStoring);
        withoutServer = newValue;
    }

    @Override
    public Optional<String> read(String path)
    {
        try
        {
            Path file = folder.resolve(path);
            Optional<String> text = Files.exists(file) && !unreadable.contains(path)
                ? Optional.of(Files.readString(file)) : Optional.empty();
            reads.merge(path, 1, Integer::sum);
            runOnce(afterText);
            return text;
        }
        catch (IOException e)
        {
            return Optional.empty();
        }
    }

    @Override
    public ProjectCheck checkWholeProject(Runnable starting, IProgressMonitor monitor) throws SonarServerException
    {
        checks++;
        checkMonitor = monitor;
        CheckConditions before = conditions;
        runOnce(duringInstallation);
        starting.run();
        CheckConditions atStart = conditions;
        runOnce(duringCheck);
        if (whole == null)
        {
            throw new SonarServerException("The engine is broken\nline 2", new IOException());
        }
        return new ProjectCheck(whole, limited,
            CheckConditions.ofCheck(before, atStart, before.engine(), conditions));
    }

    @Override
    public CheckConditions checkConditions()
    {
        CheckConditions read = conditions;
        runOnce(onConditions);
        return read;
    }

    @Override
    public CheckStore checks()
    {
        return checkStore;
    }

    @Override
    public ServerAccess server()
    {
        return this;
    }

    @Override
    public Optional<SonarConnection> connection()
    {
        return Optional.ofNullable(settings.serverUrl()).map(url -> SonarConnection.of(url, token, 10));
    }

    @Override
    public Object revision()
    {
        return token;
    }

    @Override
    public IServerDataClient client(SonarConnection used)
    {
        runOnce(afterToken);
        IServerDataClient client =
            new SonarDataClient(clients.computeIfAbsent(used, SonarHttpClient::new));
        return (IServerDataClient)Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] { IServerDataClient.class }, (proxy, method, arguments) ->
            {
                try
                {
                    return method.invoke(client, arguments);
                }
                catch (InvocationTargetException e)
                {
                    throw e.getCause();
                }
                finally
                {
                    if ("source".equals(method.getName()))
                    {
                        runOnce(afterSource);
                    }
                }
            });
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
        clients.values().forEach(SonarHttpClient::close);
    }
}
