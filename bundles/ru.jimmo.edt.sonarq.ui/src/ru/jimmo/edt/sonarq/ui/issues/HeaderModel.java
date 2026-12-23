/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * The first line of the view.
 *
 * @param project the name of the workspace project, not {@code null}
 * @param scope the branch or the merge request, or {@code null} when it is not known
 * @param shortScope the branch or the merge request for a narrow panel, or {@code null}
 * @param scopeHint the tooltip of the branch: its whole name and why it is shown, not {@code null}
 * @param dot the colour of the state, not {@code null}
 * @param state the state in words, not {@code null}
 * @param shortState the state for a narrow panel, not {@code null}
 * @param stateHint the tooltip of the state: the full sentence and what else is worth knowing, not {@code null}
 * @param action the text of the button, not {@code null}
 * @param refreshing whether the issues are being loaded, so that the button cancels it
 * @param stopping whether it was cancelled already, so that the button does nothing
 */
public record HeaderModel(String project, String scope, String shortScope, String scopeHint, Dot dot,
    String state, String shortState, String stateHint, String action, boolean refreshing, boolean stopping)
{
    /** The kinds of the state. The text always repeats what the colour says. */
    public enum Dot
    {
        /** The list is current. */
        GOOD,
        /** Something is in progress. */
        BUSY,
        /** The list is outdated or incomplete. */
        WARNING,
        /** Nothing to report. */
        NONE
    }
}
