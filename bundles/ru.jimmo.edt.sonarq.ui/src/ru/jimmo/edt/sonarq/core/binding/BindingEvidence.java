/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

/** What the choice of a SonarQube project is based on. */
public enum BindingEvidence
{
    /** The server names the repository of the EDT project, with the same host and path. */
    REPOSITORY_ADDRESS,
    /**
     * The path of the repository: in the project key, or in the repository address on the server when only
     * the host differs.
     */
    KEY_PATH,
    /**
     * Only the name. Projects made from one standard configuration have mostly the same files, so matching
     * files do not make a name sure.
     */
    NAME,
    /** No project was chosen. */
    NONE
}
