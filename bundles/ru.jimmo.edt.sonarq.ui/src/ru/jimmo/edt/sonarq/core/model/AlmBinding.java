/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

/**
 * The repository a SonarQube project is bound to in its DevOps platform integration.
 *
 * @param alm the platform, e.g. {@code "gitlab"}, not {@code null}
 * @param repository the platform's repository identifier, not {@code null}
 * @param repositoryUrl the web address of the repository, not {@code null}, empty when the server omits it
 */
public record AlmBinding(String alm, String repository, String repositoryUrl)
{
}
