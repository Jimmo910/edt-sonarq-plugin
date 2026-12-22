/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation.ServerWork;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.IssueSearchPage;
import ru.jimmo.edt.sonarq.core.serverdata.ParallelRequests.Answers;
import ru.jimmo.edt.sonarq.core.state.Completeness;

/** Reads the security hotspots to review. */
final class HotspotLoader
{
    /**
     * The hotspots.
     *
     * @param state whether they could be read, not {@code null}
     * @param list the hotspots as issues; empty and with the failure when they were skipped, not {@code null}
     */
    record Hotspots(HotspotState state, LoadedList list)
    {
    }

    private HotspotLoader()
    {
    }

    /**
     * Reads the list. A failure other than a refusal makes it partial.
     *
     * @param client the client, not {@code null}
     * @param scope what to read, not {@code null}
     * @param monitor stops the requests when cancelled, not {@code null}
     * @return the hotspots, never {@code null}
     * @throws SonarServerException if the thread was interrupted
     */
    static Hotspots load(IServerDataClient client, AnalysedScope scope, IProgressMonitor monitor)
        throws SonarServerException
    {
        IssueSearchPage first;
        try
        {
            first = client.hotspots(scope, 1);
        }
        catch (SonarServerException e)
        {
            Interruption.rethrow(e);
            return switch (e.getKind())
            {
                case UNAUTHORIZED, FORBIDDEN, NOT_FOUND -> new Hotspots(HotspotState.SKIPPED,
                    new LoadedList(List.of(), 0, Completeness.COMPLETE, e.getKind()));
                default -> new Hotspots(HotspotState.LOADED,
                    new LoadedList(List.of(), 0, Completeness.PARTIAL, e.getKind()));
            };
        }
        int reachable = Math.min(first.total(), IServerDataClient.MAX_RESULTS);
        List<ServerWork<IssueSearchPage>> requests = new ArrayList<>();
        for (int page = 2; (page - 1) * IServerDataClient.PAGE_SIZE < reachable; page++)
        {
            int number = page;
            requests.add(() -> client.hotspots(scope, number));
        }
        Answers<IssueSearchPage> rest = ParallelRequests.run(requests, monitor, page ->
        {
        });
        PageCollector collector = new PageCollector();
        collector.add(first);
        rest.results().stream().filter(page -> page != null).forEach(collector::add);
        return new Hotspots(HotspotState.LOADED, collector.finish(first.total(), first.total() > reachable,
            rest.failure() != null ? rest.failure().getKind() : null));
    }
}
