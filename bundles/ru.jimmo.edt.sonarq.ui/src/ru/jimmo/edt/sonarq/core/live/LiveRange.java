/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

/**
 * A range of text: 0-based lines and UTF-16 columns, the end is exclusive.
 *
 * @param startLine the first line
 * @param startColumn the column in the first line
 * @param endLine the last line
 * @param endColumn the column in the last line
 */
public record LiveRange(int startLine, int startColumn, int endLine, int endColumn)
{
}
