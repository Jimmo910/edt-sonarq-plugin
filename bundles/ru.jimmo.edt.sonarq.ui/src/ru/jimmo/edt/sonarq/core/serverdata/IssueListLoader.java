/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation.ServerWork;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.IssueFacet;
import ru.jimmo.edt.sonarq.core.model.IssueSearch;
import ru.jimmo.edt.sonarq.core.model.IssueSearchPage;
import ru.jimmo.edt.sonarq.core.serverdata.ParallelRequests.Answers;

/** Reads the unresolved issues of a branch or a merge request once, however many there are. */
final class IssueListLoader
{
    private final IServerDataClient client;

    private final IProgressMonitor monitor;

    private final LoadProgress progress;

    private int loaded;

    IssueListLoader(IServerDataClient client, IProgressMonitor monitor, LoadProgress progress)
    {
        this.client = client;
        this.monitor = monitor;
        this.progress = progress;
    }

    /**
     * Reads the list.
     *
     * @param scope what to read, not {@code null}
     * @return the list, partial when a request after the first one failed, never {@code null}
     * @throws SonarServerException if the first request failed or the thread was interrupted
     * @throws OperationCanceledException if the monitor was cancelled
     */
    LoadedList load(AnalysedScope scope) throws SonarServerException
    {
        loaded = 0;
        SearchPart root = new SearchPart(new IssueSearch(scope, Map.of(), IssueFacet.SEVERITY));
        List<SearchPart> planned = new ArrayList<>();
        SonarServerException failure = plan(root, planned);
        if (planned.isEmpty())
        {
            throw failure;
        }
        if (failure == null)
        {
            failure = readPages(planned, root.total());
        }
        PageCollector collector = new PageCollector();
        root.collect(collector);
        return collector.finish(root.total(), root.isCapped(), failure != null ? failure.getKind() : null);
    }

    /** Reads first pages, level by level, until every part fits or cannot be split. */
    private SonarServerException plan(SearchPart root, List<SearchPart> planned) throws SonarServerException
    {
        List<SearchPart> level = List.of(root);
        while (!level.isEmpty())
        {
            List<ServerWork<IssueSearchPage>> requests = new ArrayList<>();
            level.forEach(part -> requests.add(page(part, 1)));
            Answers<IssueSearchPage> answers = ParallelRequests.run(requests, monitor, page ->
            {
            });
            List<SearchPart> next = new ArrayList<>();
            for (int i = 0; i < level.size(); i++)
            {
                SearchPart part = level.get(i);
                IssueSearchPage first = answers.results().get(i);
                if (first != null)
                {
                    next.addAll(part.plan(first));
                    planned.add(part);
                    count(part.readsPages() ? first.received() : 0, root.total());
                }
            }
            if (answers.failure() != null)
            {
                return answers.failure();
            }
            level = next;
        }
        return null;
    }

    private SonarServerException readPages(List<SearchPart> parts, int total) throws SonarServerException
    {
        List<SearchPart> owners = new ArrayList<>();
        List<ServerWork<IssueSearchPage>> requests = new ArrayList<>();
        for (SearchPart part : parts)
        {
            for (int number = 2; number <= part.lastPage(); number++)
            {
                owners.add(part);
                requests.add(page(part, number));
            }
        }
        Answers<IssueSearchPage> answers =
            ParallelRequests.run(requests, monitor, page -> count(page.received(), total));
        for (int i = 0; i < owners.size(); i++)
        {
            owners.get(i).addPage(answers.results().get(i));
        }
        return answers.failure();
    }

    private ServerWork<IssueSearchPage> page(SearchPart part, int number)
    {
        return () -> client.issues(part.search(), number);
    }

    private void count(int received, int total)
    {
        loaded += received;
        progress.loaded(Math.min(loaded, total), total);
    }
}
