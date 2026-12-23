/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.localanalysis.DiagnosticsCatalog;

/** Finds the names and the descriptions of the rules. */
@FunctionalInterface
public interface RuleTexts
{
    /**
     * @param rule the rule without the name of its repository, not {@code null}
     * @return the entry of the catalogue, empty when the rule is not known
     */
    Optional<DiagnosticsCatalog.Entry> find(String rule);

    /**
     * @return another object as soon as other texts are found, never {@code null}
     */
    default Object revision()
    {
        return this;
    }

    /**
     * @param entries the local catalogue, not {@code null}
     * @return the texts of the catalogue, never {@code null}
     */
    static RuleTexts of(Collection<DiagnosticsCatalog.Entry> entries)
    {
        Map<String, DiagnosticsCatalog.Entry> byKey = new HashMap<>();
        entries.forEach(entry -> byKey.put(shortKey(entry.key()), entry));
        return rule -> Optional.ofNullable(byKey.get(rule));
    }

    /**
     * @param ruleKey the full key, not {@code null}
     * @return the key without the name of the repository, never {@code null}
     */
    static String shortKey(String ruleKey)
    {
        return ruleKey.substring(ruleKey.indexOf(':') + 1);
    }
}
