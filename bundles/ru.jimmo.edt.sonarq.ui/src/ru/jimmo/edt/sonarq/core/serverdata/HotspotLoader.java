/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.client.FailureNote;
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
    private static final int ATTEMPTS = 2;

    private HotspotLoader()
    {
    }

    /**
     * Reads the list, once more when it changed meanwhile. A failure other than a refusal makes it partial.
     *
     * @param client the client, not {@code null}
     * @param scope what to read, not {@code null}
     * @param monitor stops the requests when cancelled, not {@code null}
     * @return the hotspots as issues, without a completeness when the server refused, never {@code null}
     * @throws SonarServerException if the thread was interrupted
     */
    static LoadedList load(IServerDataClient client, AnalysedScope scope, IProgressMonitor monitor)
        throws SonarServerException
    {
        for (int attempt = 1;; attempt++)
        {
            LoadedList list = read(client, scope, monitor);
            boolean changed = list.completeness() == Completeness.PARTIAL && list.failure() == null;
            if (!changed || attempt == ATTEMPTS)
            {
                return list;
            }
        }
    }

    private static LoadedList read(IServerDataClient client, AnalysedScope scope, IProgressMonitor monitor)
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
            Completeness completeness = switch (e.getKind())
            {
                case UNAUTHORIZED, FORBIDDEN, NOT_FOUND -> null;
                default -> Completeness.PARTIAL;
            };
            return new LoadedList(List.of(), 0, completeness, e.getKind(), FailureNote.of(e), true);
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
        List<IssueSearchPage> pages = new ArrayList<>(List.of(first));
        rest.results().stream().filter(Objects::nonNull).forEach(pages::add);
        PageCollector collector = new PageCollector();
        pages.forEach(collector::add);
        return collector.finish(first.total(), first.total() > reachable, PageCollector.agree(pages),
            rest.failure(), requests.isEmpty());
    }
}
