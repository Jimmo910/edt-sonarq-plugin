/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

/** How sure it is that a found SonarQube project belongs to an EDT project. */
public enum BindingConfidence
{
    /** The server says that the only such project is bound to the repository of the EDT project. */
    CONFIRMED,
    /**
     * Exactly one project matches, and its files are the files of the EDT project. Whether the user has to
     * confirm it depends on the {@link BindingEvidence}.
     */
    LIKELY,
    /** There are similar projects, but none of them can be chosen without the user. */
    AMBIGUOUS,
    /** Nothing was found. */
    NONE
}
