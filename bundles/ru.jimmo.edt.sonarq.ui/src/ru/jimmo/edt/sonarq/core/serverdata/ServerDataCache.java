/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.state.Completeness;

/**
 * What was loaded from one server, on disk: for a start without the network and to spare requests.
 *
 * <p>Analysed texts are kept apart from the lists, so that many texts never push out the lists. The address of the
 * server is only a part of hashed keys, and neither it nor the token is written. All users of one server must share one
 * instance: it keeps an older list from replacing a newer one.
 */
public final class ServerDataCache
{
    private static final long TEXTS_LIMIT = 200L << 20;

    private static final long LISTS_LIMIT = 100L << 20;

    /** Changes with the format of the entries, which makes old ones unreachable. */
    private static final String FORMAT = "2"; //$NON-NLS-1$

    private final String server;

    private final DiskCache texts;

    private final DiskCache lists;

    /** The {@link LoadedLayer#order()} of the lists stored so far; also guards their writing. */
    private final Map<AnalysedScope, Long> storedOrders = new HashMap<>();

    /**
     * @param folder the folder for the files, may be shared by several servers, not {@code null}
     * @param serverUrl the address of the server, not {@code null}
     */
    public ServerDataCache(Path folder, String serverUrl)
    {
        this(folder, serverUrl, TEXTS_LIMIT, LISTS_LIMIT);
    }

    ServerDataCache(Path folder, String serverUrl, long textsLimit, long listsLimit)
    {
        this.server = serverUrl;
        this.texts = new DiskCache(folder.resolve("texts"), textsLimit); //$NON-NLS-1$
        this.lists = new DiskCache(folder.resolve("lists"), listsLimit); //$NON-NLS-1$
    }

    /**
     * Returns the last complete issues of a scope.
     *
     * @param scope the scope, not {@code null}
     * @return the issues with the time they were loaded, empty when there are none
     */
    public Optional<LoadedLayer> issues(AnalysedScope scope)
    {
        return list("issues", parts(scope)).flatMap(json -> LayerCodec.read(json, scope)); //$NON-NLS-1$
    }

    /**
     * Keeps a layer for a start without the network. To be called once {@code ProjectIssues.acceptRefresh} accepted
     * its issues. A layer without a complete list of issues is ignored, and so is one whose loading started before
     * that of the stored one. Hotspots the layer lacks are taken over from the stored one. Writes to the disk, so it
     * must not run on the UI thread.
     *
     * @param layer the accepted layer, not {@code null}
     */
    public void storeIssues(LoadedLayer layer)
    {
        if (!layer.isLoaded() || layer.issues().completeness() != Completeness.COMPLETE)
        {
            return;
        }
        synchronized (storedOrders)
        {
            if (layer.order() < storedOrders.getOrDefault(layer.scope(), 0L))
            {
                return;
            }
            LoadedLayer whole = layer.issues().hotspots() == Completeness.COMPLETE ? layer
                : issues(layer.scope()).map(layer::withHotspotsOf).orElse(layer);
            storeList("issues", LayerCodec.write(whole), parts(layer.scope())); //$NON-NLS-1$
            storedOrders.put(layer.scope(), layer.order());
        }
    }

    /**
     * Returns the scope that was loaded last for a local branch.
     *
     * @param projectKey the project key, not {@code null}
     * @param localBranch the branch of {@link ScopeRequest#branch()}, or {@code null}
     * @return the scope, empty when none was loaded
     */
    public Optional<ServerScope> scope(String projectKey, String localBranch)
    {
        return list("scope", projectKey, nullable(localBranch)).flatMap(ScopeCodec::read); //$NON-NLS-1$
    }

    /**
     * Remembers a scope for a start without the network.
     *
     * @param localBranch the branch of {@link ScopeRequest#branch()} it was resolved for, or {@code null}
     * @param scope the scope, not {@code null}
     */
    public void storeScope(String localBranch, ServerScope scope)
    {
        storeList("scope", ScopeCodec.write(scope), scope.projectKey(), nullable(localBranch)); //$NON-NLS-1$
    }

    Optional<String> profile(String projectKey)
    {
        return list("profile", projectKey); //$NON-NLS-1$
    }

    void storeProfile(String projectKey, String json)
    {
        storeList("profile", json, projectKey); //$NON-NLS-1$
    }

    Optional<String> text(AnalysedScope scope, AnalysisStamp analysis, String path)
    {
        return texts.get(textKey(scope, analysis, path)).map(ServerDataCache::decode);
    }

    void storeText(AnalysedScope scope, AnalysisStamp analysis, String path, String text)
    {
        texts.put(textKey(scope, analysis, path), encode(text));
    }

    private String textKey(AnalysedScope scope, AnalysisStamp analysis, String path)
    {
        String[] parts = parts(scope);
        return key("text", parts[0], parts[1], parts[2], analysis.identity(scope), path); //$NON-NLS-1$
    }

    private Optional<String> list(String kind, String... parts)
    {
        return lists.get(key(kind, parts)).map(ServerDataCache::decode);
    }

    private void storeList(String kind, String content, String... parts)
    {
        lists.put(key(kind, parts), encode(content));
    }

    private static String[] parts(AnalysedScope scope)
    {
        return new String[] {scope.projectKey(), nullable(scope.branch()), nullable(scope.mergeRequest())};
    }

    /** Tells an absent value from an empty one. */
    private static String nullable(String value)
    {
        return value == null ? "-" : '+' + value; //$NON-NLS-1$
    }

    /** Joins the parts with their lengths, so that different parts never give the same key. */
    private String key(String kind, String... parts)
    {
        StringBuilder key = new StringBuilder(FORMAT).append(kind);
        key.append(server.length()).append(':').append(server);
        for (String part : parts)
        {
            key.append(part.length()).append(':').append(part);
        }
        return key.toString();
    }

    private static byte[] encode(String text)
    {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String decode(byte[] bytes)
    {
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
