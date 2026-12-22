/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * The texts of one row.
 *
 * @param severity the severity, not {@code null}
 * @param severityName the severity in words, not {@code null}
 * @param message the message, not {@code null}
 * @param module the name of the module, not {@code null}
 * @param path the full path, empty when the issue has no file, not {@code null}
 * @param origin the origin, not {@code null}
 * @param originName the origin in words, not {@code null}
 * @param originHint what the origin means, not {@code null}
 * @param line the line, or a dash when there is none, not {@code null}
 * @param lineHint what is special about the line, empty when nothing is, not {@code null}
 * @param rule the rule without the name of its repository, not {@code null}
 * @param ruleHint the name and the full key of the rule, not {@code null}
 */
public record RowTexts(SeverityGroup severity, String severityName, String message, String module, String path,
    OriginKind origin, String originName, String originHint, String line, String lineHint, String rule,
    String ruleHint)
{
}
