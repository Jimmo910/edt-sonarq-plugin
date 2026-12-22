/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

/**
 * A SonarQube project the user can choose from.
 *
 * @param key the project key, not {@code null}
 * @param name the project name, not {@code null}
 * @param exact whether the name or the key matches exactly, as opposed to a merely similar name
 */
public record BindingCandidate(String key, String name, boolean exact)
{
}
