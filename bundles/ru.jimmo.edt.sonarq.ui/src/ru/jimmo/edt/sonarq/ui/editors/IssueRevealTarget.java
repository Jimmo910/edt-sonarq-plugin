/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import org.eclipse.core.resources.IFile;

/**
 * A view that can show one issue of its list. The issues view offers this as an adapter, or implements it itself,
 * so that the actions in the editor can lead there.
 */
public interface IssueRevealTarget
{
    /**
     * Selects an issue and shows its details, the description of its rule included. Called in the UI thread.
     *
     * @param file the file of the issue, not {@code null}
     * @param issueKey the value of the issue's {@link ru.jimmo.edt.sonarq.core.merge.IssueId}, not {@code null}
     * @return whether the issue was found
     */
    boolean reveal(IFile file, String issueKey);
}
