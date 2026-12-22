/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.util.Optional;

import ru.jimmo.edt.sonarq.core.model.AlmBinding;
import ru.jimmo.edt.sonarq.core.model.ComponentInfo;
import ru.jimmo.edt.sonarq.core.model.ResultPage;

/** The SonarQube Web API operations needed to find the SonarQube project of an EDT project. */
public interface IBindingClient
{
    /**
     * Searches projects by name. The search is fuzzy: it matches parts of names, and its order says nothing
     * about how well a project matches.
     *
     * @param name the name to search for, at least two characters, not {@code null}
     * @param page the 1-based page number
     * @return the page, never {@code null}
     * @throws SonarServerException if the call fails
     */
    ResultPage<ComponentInfo> searchProjectsPage(String name, int page) throws SonarServerException;

    /**
     * Returns the repository a project is bound to.
     *
     * @param projectKey the project key, not {@code null}
     * @return the binding, or empty when it is unknown: the project has none, the token has no right to see
     *     it (HTTP 401 or 403), or the server does not have this endpoint (HTTP 404)
     * @throws SonarServerException if the call fails for any other reason
     */
    Optional<AlmBinding> projectBinding(String projectKey) throws SonarServerException;

    /**
     * Lists the files of the main branch of a project.
     *
     * @param projectKey the project key, not {@code null}
     * @param page the 1-based page number
     * @return the page with {@code /}-separated file paths, never {@code null}
     * @throws SonarServerException if the call fails
     */
    ResultPage<String> projectFilesPage(String projectKey, int page) throws SonarServerException;
}
