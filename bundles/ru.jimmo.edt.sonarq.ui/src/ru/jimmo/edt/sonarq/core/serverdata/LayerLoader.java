/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.serverdata.HotspotLoader.Hotspots;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;

/**
 * Loads the issues and hotspots of one branch or merge request.
 *
 * <p>A new analysis may finish between two pages. The last analysis is compared before and after, and the list is
 * read once more when it changed or the pages do not add up; after that it is given out as partial.
 */
final class LayerLoader
{
    private static final int ATTEMPTS = 2;

    private final IServerDataClient client;

    private final IProgressMonitor monitor;

    private final LoadProgress progress;

    LayerLoader(IServerDataClient client, IProgressMonitor monitor, LoadProgress progress)
    {
        this.client = client;
        this.monitor = monitor;
        this.progress = progress;
    }

    /**
     * Loads the layer.
     *
     * @param scope what to load, not {@code null}
     * @param source the name of the branch or the merge request for {@link ServerIssues#source()}, not {@code null}
     * @return the layer, never {@code null}
     * @throws SonarServerException if nothing could be loaded
     * @throws OperationCanceledException if the monitor was cancelled
     */
    LoadedLayer load(AnalysedScope scope, String source) throws SonarServerException
    {
        AnalysisStamp before = AnalysisStamps.read(client, scope);
        for (int attempt = 1;; attempt++)
        {
            LoadedList issues = new IssueListLoader(client, monitor, progress).load(scope);
            Hotspots hotspots = HotspotLoader.load(client, scope, monitor);
            FailureKind failure = failureOf(issues, hotspots);
            AnalysisStamp after = AnalysisStamp.UNKNOWN;
            try
            {
                after = AnalysisStamps.read(client, scope);
            }
            catch (SonarServerException e)
            {
                Interruption.rethrow(e);
                failure = failure != null ? failure : e.getKind();
            }
            boolean sameAnalysis = before.equals(after);
            Completeness completeness = sameAnalysis && failure == null
                ? worse(issues.completeness(), hotspots.list().completeness()) : Completeness.PARTIAL;
            if (completeness != Completeness.PARTIAL || failure != null || attempt == ATTEMPTS)
            {
                AnalysisStamp analysis = sameAnalysis ? before : AnalysisStamp.UNKNOWN;
                List<SonarIssue> all = new ArrayList<>(issues.issues());
                all.addAll(hotspots.list().issues());
                ServerIssues result = new ServerIssues(source, analysis.revision(),
                    ComponentKeys.withoutScope(all, scope.projectKey()), completeness,
                    issues.total() + hotspots.list().total(), Instant.now());
                return new LoadedLayer(scope, result, analysis, hotspots.state(), failure);
            }
            before = after;
        }
    }

    private static FailureKind failureOf(LoadedList issues, Hotspots hotspots)
    {
        if (issues.failure() != null)
        {
            return issues.failure();
        }
        return hotspots.state() == HotspotState.LOADED ? hotspots.list().failure() : null;
    }

    private static Completeness worse(Completeness one, Completeness other)
    {
        return one.compareTo(other) >= 0 ? one : other;
    }
}
