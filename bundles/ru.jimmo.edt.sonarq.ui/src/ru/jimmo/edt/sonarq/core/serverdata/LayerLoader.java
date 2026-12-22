/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.FailureNote;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;

/**
 * Loads the issues and hotspots of one branch or merge request.
 *
 * <p>A new analysis may finish between two requests. The last analysis is compared before and after, and everything
 * is read once more when it changed; after that it is given out as partial. When the server does not tell the
 * analysis at all, only a list that came in one request is taken for complete.
 *
 * <p>A server gives an empty list also for a project that was never analysed, was deleted or may not be read. Without
 * the history of the analyses an empty list of a branch is a failure, unless the project may be read and the date of
 * an analysis is known.
 */
final class LayerLoader
{
    private static final int ATTEMPTS = 2;

    private static final AtomicLong LOADS = new AtomicLong();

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
     * @throws SonarServerException if the issues could not be loaded at all
     * @throws OperationCanceledException if the monitor was cancelled
     */
    LoadedLayer load(AnalysedScope scope, String source) throws SonarServerException
    {
        long order = LOADS.incrementAndGet();
        AnalysisStamp before = AnalysisStamps.read(client, scope);
        for (int attempt = 1;; attempt++)
        {
            LoadedList issues = new IssueListLoader(client, monitor, progress).load(scope);
            LoadedList hotspots = HotspotLoader.load(client, scope, monitor);
            FailureKind failure = issues.failure();
            FailureNote note = issues.note();
            AnalysisStamp after = AnalysisStamp.UNKNOWN;
            boolean sameAnalysis;
            try
            {
                after = AnalysisStamps.read(client, scope);
                sameAnalysis = !before.isKnown() && !after.isKnown() || before.isSameAnalysis(after);
            }
            catch (SonarServerException e)
            {
                Interruption.rethrow(e);
                if (failure == null)
                {
                    failure = e.getKind();
                    note = FailureNote.of(e);
                }
                sameAnalysis = false;
            }
            if (sameAnalysis || failure != null || attempt == ATTEMPTS)
            {
                AnalysisStamp analysis = sameAnalysis ? before : AnalysisStamp.UNKNOWN;
                List<SonarIssue> all = new ArrayList<>(issues.issues());
                all.addAll(hotspots.issues());
                if (sameAnalysis && !AnalysisStamps.isFromHistory(before) && failure == null && all.isEmpty()
                    && !scope.isMergeRequest())
                {
                    SonarServerException doubt = AnalysisStamps.whyUnknown(client, scope, before);
                    if (doubt != null)
                    {
                        throw doubt;
                    }
                }
                ServerIssues result = new ServerIssues(source, analysis.identity(scope), analysis.revision(),
                    ComponentKeys.withoutScope(all, scope.projectKey()), verified(issues, sameAnalysis, analysis),
                    verified(hotspots, sameAnalysis, analysis), Map.of(), issues.total() + hotspots.total(),
                    Instant.now());
                return new LoadedLayer(scope, result, analysis, hotspots.failure(), failure, note, order);
            }
            before = after;
        }
    }

    /** Returns {@code null} for a list the server refused to give. */
    private static Completeness verified(LoadedList list, boolean sameAnalysis, AnalysisStamp analysis)
    {
        boolean ofOneAnalysis = sameAnalysis && (analysis.isKnown() || list.singleRequest());
        return ofOneAnalysis || list.completeness() == null ? list.completeness() : Completeness.PARTIAL;
    }
}
