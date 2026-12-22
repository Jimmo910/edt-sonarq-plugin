/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.List;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.state.Completeness;

/**
 * A list of issues read page by page.
 *
 * @param issues the issues without duplicates, not {@code null}
 * @param total the number of issues the server reported
 * @param completeness how much was read, not {@code null}
 * @param failure why some pages are missing, or {@code null} when no request failed
 */
record LoadedList(List<SonarIssue> issues, int total, Completeness completeness, FailureKind failure)
{
}
