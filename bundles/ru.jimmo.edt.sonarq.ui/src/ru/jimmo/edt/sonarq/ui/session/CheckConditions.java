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
}
