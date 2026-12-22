/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

/**
 * A SonarQube project branch.
 *
 * @param name the branch name, not {@code null}
 * @param main whether this is the project's main branch
 * @param analysisDate the date of the last analysis as the server wrote it, empty when it is not known, not
 *     {@code null}
 */
public record BranchInfo(String name, boolean main, String analysisDate)
{
    /**
     * Creates a branch without a known analysis.
     *
     * @param name the branch name, not {@code null}
     * @param main whether this is the project's main branch
     */
    public BranchInfo(String name, boolean main)
    {
        this(name, main, ""); //$NON-NLS-1$
    }
}
