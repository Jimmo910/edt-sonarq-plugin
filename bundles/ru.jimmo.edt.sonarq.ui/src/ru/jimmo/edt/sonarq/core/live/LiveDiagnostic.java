/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/**
 * One finding of the live analysis.
 *
 * @param ruleKey the rule key in the form of the server, {@code bsl-language-server:NAME}
 * @param severity the severity of the rule in the profile, or the one the engine gave
 * @param message the message in the language of the configuration
 * @param range the exact place
 */
public record LiveDiagnostic(String ruleKey, SonarSeverity severity, String message, LiveRange range)
{
}
