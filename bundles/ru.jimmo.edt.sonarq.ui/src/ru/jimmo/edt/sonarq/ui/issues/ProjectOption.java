/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * A workspace project the user can switch the view to.
 *
 * @param id the value given back to {@link IssuesActions#chooseProject(String)}, not {@code null}
 * @param name the name to show, not {@code null}
 */
public record ProjectOption(String id, String name)
{
}
