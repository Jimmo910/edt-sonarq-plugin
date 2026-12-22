/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

import java.util.List;

/**
 * One page of a SonarQube Web API list.
 *
 * @param <T> the item type
 * @param items the items of this page, not {@code null}
 * @param pageIndex the 1-based page number
 * @param pageSize the page size the server used
 * @param total the number of items on all pages
 */
public record ResultPage<T>(List<T> items, int pageIndex, int pageSize, int total)
{
    /** Defensively copies {@code items}. */
    public ResultPage
    {
        items = List.copyOf(items);
    }

    /**
     * Tells whether the list goes on after this page.
     *
     * @return {@code true} when there is a next page
     */
    public boolean hasNext()
    {
        return !items.isEmpty() && (long)pageIndex * pageSize < total;
    }
}
