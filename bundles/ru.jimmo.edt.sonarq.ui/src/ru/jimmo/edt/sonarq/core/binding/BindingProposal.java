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
 * @param evidence what the choice is based on, not {@code null}
 * @param projectKey the key of the chosen project, empty when none was chosen
 * @param projectName the name of the chosen project, empty when none was chosen
 * @param prefixCheck the path prefix and how it was verified, {@code null} when no project was chosen
 * @param candidates all found projects, the chosen one and then the exact matches first, not {@code null}
 * @param searchedNames the names the server was searched by, not {@code null}
 */
public record BindingProposal(BindingConfidence confidence, BindingEvidence evidence, String projectKey,
    String projectName, PrefixCheck prefixCheck, List<BindingCandidate> candidates,
    List<String> searchedNames)
{
    /** Defensively copies the lists. */
    public BindingProposal
    {
        candidates = List.copyOf(candidates);
        searchedNames = List.copyOf(searchedNames);
    }

    /**
     * Creates a proposal without a chosen project.
     *
     * @param confidence {@link BindingConfidence#AMBIGUOUS} or {@link BindingConfidence#NONE}
     * @param candidates the projects to choose from, not {@code null}
     * @param searchedNames the names the server was searched by, not {@code null}
     * @return the proposal, never {@code null}
     */
    public static BindingProposal undecided(BindingConfidence confidence, List<BindingCandidate> candidates,
        List<String> searchedNames)
    {
        return new BindingProposal(confidence, BindingEvidence.NONE, "", "", null, //$NON-NLS-1$ //$NON-NLS-2$
            candidates, searchedNames);
    }

    /**
     * Tells whether the chosen project may be used without asking the user. A project chosen by
     * {@link BindingEvidence#NAME} is only a suggestion.
     *
     * @return {@code true} when the repository is the same
     */
    public boolean isUsable()
    {
        return confidence == BindingConfidence.CONFIRMED
            || evidence == BindingEvidence.KEY_PATH && prefixCheck.passed();
    }
}
