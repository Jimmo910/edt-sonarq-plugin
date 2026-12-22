/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.List;
import java.util.Objects;

/**
 * The active BSL rules of a project.
 *
 * @param key the key of the quality profile, not {@code null}
 * @param name its name, not {@code null}
 * @param rulesUpdatedAt when its rules changed last as the server wrote it, may be empty, not {@code null}
 * @param pages the answers of {@code api/rules/search} with the active rules, their parameters and severities, all
 *     pages in order, not {@code null}
 */
public record QualityProfile(String key, String name, String rulesUpdatedAt, List<String> pages)
{
    /** Copies the list. */
    public QualityProfile
    {
        Objects.requireNonNull(key);
        Objects.requireNonNull(name);
        Objects.requireNonNull(rulesUpdatedAt);
        pages = List.copyOf(pages);
    }
}
