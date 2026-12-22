/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * A query for unresolved issues.
 *
 * @param scope where to search, not {@code null}
 * @param filters the values the issues must have, not {@code null}
 * @param facet the property to count the values of, or {@code null} for none
 */
public record IssueSearch(AnalysedScope scope, Map<IssueFacet, String> filters, IssueFacet facet)
{
    /** Copies the filters. */
    public IssueSearch
    {
        Map<IssueFacet, String> copy = new EnumMap<>(IssueFacet.class);
        copy.putAll(filters);
        filters = Collections.unmodifiableMap(copy);
    }

    /**
     * Narrows this query to one value of its facet and counts the values of the next one.
     *
     * @param value the value, or {@code null} to change only the facet
     * @return the narrower query, never {@code null}
     */
    public IssueSearch narrow(String value)
    {
        Map<IssueFacet, String> narrowed = new EnumMap<>(IssueFacet.class);
        narrowed.putAll(filters);
        if (value != null)
        {
            narrowed.put(facet, value);
        }
        return new IssueSearch(scope, narrowed, facet.next());
    }
}
