/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * A complete result of the live engine for one text. An incomplete run has no such object.
 *
 * @param engine identifies the engine version and the profile; only results with equal values are compared,
 *     not {@code null}
 * @param text the analysed text, not {@code null}
 * @param evaluatedRules the keys of the rules the engine ran, spelled as the server spells them, not
 *     {@code null}
 * @param issues the diagnostics, with rule keys spelled as the server spells them, not {@code null}
 */
public record LiveAnalysis(String engine, SourceText text, Set<String> evaluatedRules, List<SonarIssue> issues)
{
    /** Copies the collections. */
    public LiveAnalysis
    {
        Objects.requireNonNull(engine);
        Objects.requireNonNull(text);
        evaluatedRules = Set.copyOf(evaluatedRules);
        issues = List.copyOf(issues);
    }
}
