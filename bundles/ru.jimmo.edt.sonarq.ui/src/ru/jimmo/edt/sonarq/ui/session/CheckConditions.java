/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;

/**
 * What the result of a check of the whole project depends on besides the modules. The results of two checks can only
 * stand for each other when it is the same.
 *
 * @param engine identifies the engine with its version, empty when there is none yet, not {@code null}
 * @param rules identifies the switched off rules, the configuration in the project and the limits of the check, not
 *     {@code null}
 */
public record CheckConditions(String engine, String rules)
{
    /** Requires both parts. */
    public CheckConditions
    {
        Objects.requireNonNull(engine);
        Objects.requireNonNull(rules);
    }

    /**
     * Tells what a check depended on. The settings may change while the engine is installed or works, and then nobody
     * knows which of them were used.
     *
     * @param before the conditions before the preparations, {@code null} when they are not known
     * @param starting the conditions right before the analyzer started, {@code null} when they are not known
     * @param usedEngine identifies the engine that was really started, {@code null} when it is not known
     * @param after the conditions after the end, {@code null} when they are not known
     * @return the conditions, or {@code null} when they are not known for sure
     */
    static CheckConditions ofCheck(CheckConditions before, CheckConditions starting, String usedEngine,
        CheckConditions after)
    {
        boolean known = before != null && starting != null && after != null
            && before.rules().equals(starting.rules()) && starting.rules().equals(after.rules())
            && after.engine().equals(usedEngine) && !usedEngine.isEmpty();
        return known ? after : null;
    }
}
