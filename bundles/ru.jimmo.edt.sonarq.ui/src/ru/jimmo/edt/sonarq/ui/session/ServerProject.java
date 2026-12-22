/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;

/**
 * A SonarQube project together with its server: a key alone says nothing, because another server may have a project with
 * the same one.
 *
 * @param serverUrl the address of the server the binding belongs to, not {@code null}
 * @param binding the binding, configured, not {@code null}
 */
public record ServerProject(String serverUrl, ProjectBinding binding)
{
    /** Rejects {@code null}. */
    public ServerProject
    {
        Objects.requireNonNull(serverUrl);
        Objects.requireNonNull(binding);
    }
}
