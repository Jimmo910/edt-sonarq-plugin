/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * A piece of a rule description.
 *
 * @param kind how to show it, not {@code null}
 * @param text the text, not {@code null}
 */
public record TextBlock(Kind kind, String text)
{
    /** The kinds of text. */
    public enum Kind
    {
        /** A heading. */
        HEADING,
        /** Plain text. */
        PARAGRAPH,
        /** Source code. */
        CODE
    }
}
