/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

/**
 * One page of the active rules of a quality profile.
 *
 * @param json the answer of the server, not {@code null}
 * @param rules the number of rules on this page
 * @param total the number of rules on all pages
 */
public record RulesPage(String json, int rules, int total)
{
}
