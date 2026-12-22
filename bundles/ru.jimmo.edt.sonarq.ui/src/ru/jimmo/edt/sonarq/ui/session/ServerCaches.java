/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import ru.jimmo.edt.sonarq.core.serverdata.ServerDataCache;

/** Keeps the only {@link ServerDataCache} of every server. All methods may be called from any thread. */
public final class ServerCaches
{
    private final Path folder;

    private final Map<String, ServerDataCache> caches = new HashMap<>();

    /**
     * @param folder the folder for all caches, created when needed, not {@code null}
     */
    public ServerCaches(Path folder)
    {
        this.folder = folder;
    }

    /**
     * @param serverUrl the address of the server, not {@code null}
     * @return its cache, never {@code null}
     */
    public synchronized ServerDataCache of(String serverUrl)
    {
        return caches.computeIfAbsent(serverUrl, url -> new ServerDataCache(folder, url));
    }
}
