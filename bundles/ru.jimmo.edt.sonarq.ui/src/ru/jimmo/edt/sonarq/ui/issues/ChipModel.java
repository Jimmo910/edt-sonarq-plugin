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
 * @param partial whether there may be more of them than the list has
 * @param enabled whether its issues are shown
 */
public record ChipModel(SeverityGroup severity, int count, boolean partial, boolean enabled)
{
    /**
     * @return the count, with a plus sign when there may be more, never {@code null}
     */
    public String number()
    {
        return partial ? count + "+" : String.valueOf(count); //$NON-NLS-1$
    }

    /**
     * @return the name of the severity with the number, never {@code null}
     */
    public String label()
    {
        return severity.title() + ' ' + number();
    }

    /**
     * @return what a click does, and that issues may be missing if so, never {@code null}
     */
    public String hint()
    {
        String action =
            IssuesMessages.format(enabled ? IssuesMessages.Severity_Hide : IssuesMessages.Severity_Show, label());
        return partial ? action + '\n' + IssuesMessages.Severity_Partial : action;
    }
}
