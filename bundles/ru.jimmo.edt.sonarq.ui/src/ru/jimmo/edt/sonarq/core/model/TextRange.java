/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

/**
 * An exact piece of source text, as SonarQube and the language server protocol describe it.
 *
 * @param startLine the 1-based first line
 * @param startColumn the 0-based column of the first character
 * @param endLine the 1-based last line
 * @param endColumn the 0-based column after the last character
 */
public record TextRange(int startLine, int startColumn, int endLine, int endColumn)
{
    /**
     * Returns this range moved by whole lines.
     *
     * @param delta how many lines to add, may be negative
     * @return the moved range, never {@code null}
     */
    public TextRange shiftLines(int delta)
    {
        return delta == 0 ? this : new TextRange(startLine + delta, startColumn, endLine + delta, endColumn);
    }

    /**
     * Tells whether two ranges share text or touch each other.
     *
     * @param other the other range, not {@code null}
     * @return {@code true} when neither range ends before the other one starts
     */
    public boolean touches(TextRange other)
    {
        return !endsBefore(other) && !other.endsBefore(this);
    }

    private boolean endsBefore(TextRange other)
    {
        return endLine < other.startLine || endLine == other.startLine && endColumn < other.startColumn;
    }
}
