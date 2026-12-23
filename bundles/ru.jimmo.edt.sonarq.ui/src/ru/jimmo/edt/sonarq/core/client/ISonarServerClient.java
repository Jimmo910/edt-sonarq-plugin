/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.util.List;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.CeTask;

/** Client for the SonarQube Web API operations used by this plug-in. */
public interface ISonarServerClient
{
    /**
     * Returns the SonarQube server version.
     *
     * @return the server version string, never {@code null}
     * @throws SonarServerException if the call fails
     */
    String serverVersion() throws SonarServerException;

    /**
     * Returns the SonarQube server edition.
     *
     * @return the lower-case edition ({@code "community"}, {@code "developer"}, {@code "enterprise"},
     *     {@code "datacenter"}), or {@code ""} when unknown (server does not expose the field)
     * @throws SonarServerException if the call fails
     */
    String serverEdition() throws SonarServerException;

    /**
     * Lists the branches of a project.
     *
     * @param projectKey the SonarQube project key, not {@code null}
     * @return the branches, never {@code null}; an empty list if the server responds with 400 or 404
     * @throws SonarServerException if the call fails for any other reason
     */
    List<BranchInfo> listBranches(String projectKey) throws SonarServerException;

    /**
     * Tells whether a server of the community edition has got branches from a plugin. Only then it knows the request
     * for merge requests.
     *
     * @param projectKey the SonarQube project key, not {@code null}
     * @return whether it analyses branches; {@code false} if the server responds with 404
     * @throws SonarServerException if the call fails for any other reason
     */
    boolean hasBranchPlugin(String projectKey) throws SonarServerException;

    /**
     * Returns the language keys configured on the server.
     *
     * @return the language keys, never {@code null}
     * @throws SonarServerException if the call fails
     */
    Set<String> serverLanguages() throws SonarServerException;

    /**
     * Fetches the status of a Compute Engine (background analysis) task.
     *
     * @param taskId the task id, not {@code null}
     * @return the task status, never {@code null}
     * @throws SonarServerException if the call fails
     */
    CeTask ceTaskStatus(String taskId) throws SonarServerException;
}
