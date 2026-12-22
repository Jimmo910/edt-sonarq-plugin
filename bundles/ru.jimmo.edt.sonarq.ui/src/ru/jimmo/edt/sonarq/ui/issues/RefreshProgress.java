/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * The progress of loading issues from the server.
 *
 * @param loaded the number of issues read so far
 * @param total the number of issues to read, {@code 0} when it is not known yet
 */
public record RefreshProgress(int loaded, int total)
{
}
