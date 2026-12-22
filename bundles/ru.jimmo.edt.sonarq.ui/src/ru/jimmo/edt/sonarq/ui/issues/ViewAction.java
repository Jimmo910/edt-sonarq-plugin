/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * A button or a link of a page or a banner.
 *
 * @param label the text, not {@code null}
 * @param look how it is drawn, not {@code null}
 * @param command what it does, not {@code null}
 */
public record ViewAction(String label, Look look, UserCommand command)
{
    /** How an action is drawn. */
    public enum Look
    {
        /** The main button of the page. */
        PRIMARY,
        /** A button. */
        BUTTON,
        /** A link. */
        LINK
    }

    static ViewAction primary(String label, UserCommand command)
    {
        return new ViewAction(label, Look.PRIMARY, command);
    }

    static ViewAction button(String label, UserCommand command)
    {
        return new ViewAction(label, Look.BUTTON, command);
    }

    /**
     * @param label the text, not {@code null}
     * @param command what it does, not {@code null}
     * @return a link, never {@code null}
     */
    public static ViewAction link(String label, UserCommand command)
    {
        return new ViewAction(label, Look.LINK, command);
    }
}
