/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.model.IssueSearch;
import ru.jimmo.edt.sonarq.core.model.IssueSearchPage;

/**
 * A query and, when it finds more than the server gives out, the narrower queries it was split into.
 *
 * <p>Split by severity, then by type, then by rule, then by directory. The counts of the facet that come with the
 * first page tell which values there are. The server counts only the most frequent rules and directories; when
 * the counts do not add up, the part also reads what it can of itself and is capped.
 */
final class SearchPart
{
    private final IssueSearch search;

    private final List<SearchPart> parts = new ArrayList<>();

    /** The pages in order, {@code null} for those not received. */
    private final List<IssueSearchPage> pages = new ArrayList<>();

    private int total;

    private boolean readsPages;

    private boolean capped;

    SearchPart(IssueSearch search)
    {
        this.search = search;
    }

    IssueSearch search()
    {
        return search;
    }

    /**
     * Takes the first page and decides how to read the rest.
     *
     * @param first the first page, not {@code null}
     * @return the narrower queries whose first pages are needed next, empty when this one is read as it is
     */
    List<SearchPart> plan(IssueSearchPage first)
    {
        total = first.total();
        pages.add(first);
        if (total > IServerDataClient.MAX_RESULTS && search.facet() != null)
        {
            split(first.facet());
        }
        else
        {
            readsPages = true;
            capped = total > IServerDataClient.MAX_RESULTS;
        }
        return parts;
    }

    private void split(Map<String, Integer> counts)
    {
        if (counts.isEmpty())
        {
            parts.add(new SearchPart(search.narrow(null)));
            return;
        }
        counts.keySet().forEach(value -> parts.add(new SearchPart(search.narrow(value))));
        int counted = counts.values().stream().mapToInt(Integer::intValue).sum();
        readsPages = counted < total;
        capped = readsPages;
    }

    /**
     * @return whether the pages of this part itself are read, and not only those of its parts
     */
    boolean readsPages()
    {
        return readsPages;
    }

    /**
     * @return the number of the last page to read, 1 when the first page is enough
     */
    int lastPage()
    {
        int reachable = readsPages ? Math.min(total, IServerDataClient.MAX_RESULTS) : 0;
        return Math.max(1, (reachable + IServerDataClient.PAGE_SIZE - 1) / IServerDataClient.PAGE_SIZE);
    }

    void addPage(IssueSearchPage page)
    {
        pages.add(page);
    }

    /**
     * Starts the pages of this part anew, without splitting it again.
     *
     * @param first the first page, not {@code null}
     */
    void restart(IssueSearchPage first)
    {
        total = first.total();
        pages.clear();
        pages.add(first);
    }

    /**
     * @return whether the pages of this part itself, if it reads any, are pages of one unchanged list; meaningful
     *     only when all of them were received
     */
    boolean ownPagesAgree()
    {
        return !readsPages || PageCollector.agree(pages.stream().filter(Objects::nonNull).toList());
    }

    /**
     * @return whether the pages agree in this part and in all its parts
     */
    boolean agrees()
    {
        return ownPagesAgree() && parts.stream().allMatch(SearchPart::agrees);
    }

    int total()
    {
        return total;
    }

    boolean isCapped()
    {
        return capped || parts.stream().anyMatch(SearchPart::isCapped);
    }

    void collect(PageCollector target)
    {
        if (readsPages)
        {
            pages.stream().filter(Objects::nonNull).forEach(target::add);
        }
        parts.forEach(part -> part.collect(target));
    }
}
