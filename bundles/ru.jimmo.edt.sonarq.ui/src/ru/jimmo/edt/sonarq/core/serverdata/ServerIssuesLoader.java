/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Objects;
import java.util.Optional;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.SubMonitor;

import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.state.Completeness;

/**
 * Loads the issues of a branch and of its merge request.
 *
 * <p>Both results go to {@code ProjectIssues.acceptRefresh}; a layer that is not loaded goes to
 * {@code failRefresh}. Complete lists are kept in the cache.
 */
public final class ServerIssuesLoader
{
    private static final int LAYER_WORK = 1000;

    private final IServerDataClient client;

    private final ServerDataCache cache;

    /**
     * @param client the client, not {@code null}
     * @param cache where complete lists are kept, not {@code null}
     */
    public ServerIssuesLoader(IServerDataClient client, ServerDataCache cache)
    {
        this.client = Objects.requireNonNull(client);
        this.cache = Objects.requireNonNull(cache);
    }

    /**
     * Loads both layers. Performs network requests, so it must not run on the UI thread.
     *
     * @param scope what to load, not {@code null}
     * @param monitor stops the loading when cancelled, not {@code null}
     * @return the layers, each with its own failure if there was one, never {@code null}
     * @throws SonarServerException if the thread was interrupted
     * @throws OperationCanceledException if the monitor was cancelled
     */
    public LoadedIssues load(ServerScope scope, IProgressMonitor monitor) throws SonarServerException
    {
        return load(scope, LoadProgress.NONE, monitor);
    }

    /**
     * Loads both layers and tells how many issues are loaded, separately for each layer, the branch first.
     *
     * @param scope what to load, not {@code null}
     * @param progress follows the loading, not {@code null}
     * @param monitor stops the loading when cancelled, not {@code null}
     * @return the layers, each with its own failure if there was one, never {@code null}
     * @throws SonarServerException if the thread was interrupted
     * @throws OperationCanceledException if the monitor was cancelled
     */
    public LoadedIssues load(ServerScope scope, LoadProgress progress, IProgressMonitor monitor)
        throws SonarServerException
    {
        Optional<AnalysedScope> mergeRequest = scope.mergeRequestScope();
        SubMonitor work = SubMonitor.convert(monitor, mergeRequest.isPresent() ? 2 * LAYER_WORK : LAYER_WORK);
        return RequestCancellation.callWith(monitor, () ->
        {
            LoadedLayer baseline =
                loadLayer(scope.baseline(), scope.branch(), progress, monitor, work.split(LAYER_WORK));
            LoadedLayer overlay = mergeRequest.isPresent() ? loadLayer(mergeRequest.get(),
                scope.mergeRequest().key(), progress, monitor, work.split(LAYER_WORK)) : null;
            return new LoadedIssues(scope, baseline, overlay);
        });
    }

    /**
     * Returns the last complete lists of a scope, for a start without the network.
     *
     * @param scope the scope, not {@code null}
     * @return the lists with the time they were loaded, empty when there is no list of the branch; the merge
     *     request is {@code null} when only its list is missing
     */
    public Optional<LoadedIssues> cached(ServerScope scope)
    {
        return cache.issues(scope.baseline()).map(baseline -> new LoadedIssues(scope, baseline,
            scope.mergeRequestScope().flatMap(cache::issues).orElse(null)));
    }

    private LoadedLayer loadLayer(AnalysedScope scope, String source, LoadProgress progress,
        IProgressMonitor cancellation, SubMonitor work) throws SonarServerException
    {
        work.setWorkRemaining(LAYER_WORK);
        int[] done = {0};
        LoadProgress reporting = (loaded, total) ->
        {
            int now = total == 0 ? LAYER_WORK : (int)((long)loaded * LAYER_WORK / total);
            work.worked(Math.max(0, now - done[0]));
            done[0] = Math.max(done[0], now);
            progress.loaded(loaded, total);
        };
        try
        {
            LoadedLayer layer = new LayerLoader(client, cancellation, reporting).load(scope, source);
            if (layer.issues().completeness() == Completeness.COMPLETE)
            {
                cache.storeIssues(layer);
            }
            return layer;
        }
        catch (SonarServerException e)
        {
            Interruption.rethrow(e);
            return LoadedLayer.failed(scope, e.getKind());
        }
    }
}
