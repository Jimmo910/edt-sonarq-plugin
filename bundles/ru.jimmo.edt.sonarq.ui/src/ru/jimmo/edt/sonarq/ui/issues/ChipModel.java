/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * A switch of one severity.
 *
 * @param severity the severity, not {@code null}
 * @param count the number of its issues in the open tab
 * @param enabled whether its issues are shown
 */
public record ChipModel(SeverityGroup severity, int count, boolean enabled)
{
}
