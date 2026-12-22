/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

/**
 * A quality profile as the list of profiles describes it.
 *
 * @param key the key, not {@code null}
 * @param name the name, not {@code null}
 * @param rulesUpdatedAt when its rules changed last as the server wrote it, empty when unknown, not
 *     {@code null}
 */
public record ProfileInfo(String key, String name, String rulesUpdatedAt)
{
}
