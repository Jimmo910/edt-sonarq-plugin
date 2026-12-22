/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

/** A property the issue search can filter by and count the values of. */
public enum IssueFacet
{
    /** The severity. */
    SEVERITY("severities"), //$NON-NLS-1$
    /** The type. */
    TYPE("types"), //$NON-NLS-1$
    /** The rule; the server counts only the most frequent ones. */
    RULE("rules"), //$NON-NLS-1$
    /** The directory of the file; the server counts only the most frequent ones. */
    DIRECTORY("directories"); //$NON-NLS-1$

    private final String parameter;

    IssueFacet(String parameter)
    {
        this.parameter = parameter;
    }

    /**
     * @return the name of the facet and of the filter in the Web API, never {@code null}
     */
    public String parameter()
    {
        return parameter;
    }

    /**
     * @return the facet to split by after this one, or {@code null} for the last one
     */
    public IssueFacet next()
    {
        return ordinal() + 1 < values().length ? values()[ordinal() + 1] : null;
    }
}
