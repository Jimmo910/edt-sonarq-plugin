/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import java.util.List;

/**
 * What {@link BindingFinder} found for an EDT project.
 *
 * @param confidence how sure the result is, not {@code null}
 * @param projectKey the key of the found project, empty unless {@link #isUsable()}
 * @param projectName the name of the found project, empty unless {@link #isUsable()}
 * @param prefixCheck the path prefix and how it was verified, {@code null} unless {@link #isUsable()}
 * @param candidates all found projects, exact matches first, not {@code null}
 * @param searchedNames the names the server was searched by, not {@code null}
 */
public record BindingProposal(BindingConfidence confidence, String projectKey, String projectName,
    PrefixCheck prefixCheck, List<BindingCandidate> candidates, List<String> searchedNames)
{
    /** Defensively copies the lists. */
    public BindingProposal
    {
        candidates = List.copyOf(candidates);
        searchedNames = List.copyOf(searchedNames);
    }

    /**
     * Creates a proposal without a project to use.
     *
     * @param confidence {@link BindingConfidence#AMBIGUOUS} or {@link BindingConfidence#NONE}
     * @param candidates the projects to choose from, not {@code null}
     * @param searchedNames the names the server was searched by, not {@code null}
     * @return the proposal, never {@code null}
     */
    public static BindingProposal undecided(BindingConfidence confidence, List<BindingCandidate> candidates,
        List<String> searchedNames)
    {
        return new BindingProposal(confidence, "", "", null, candidates, searchedNames); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /**
     * Tells whether the found project may be used without asking the user.
     *
     * @return {@code true} for {@link BindingConfidence#CONFIRMED} and {@link BindingConfidence#LIKELY}
     */
    public boolean isUsable()
    {
        return confidence == BindingConfidence.CONFIRMED || confidence == BindingConfidence.LIKELY;
    }
}
