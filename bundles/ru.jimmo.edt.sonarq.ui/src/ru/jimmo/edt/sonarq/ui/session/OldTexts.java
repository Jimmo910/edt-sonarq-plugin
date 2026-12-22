/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Set;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.scope.LocalChange;
import ru.jimmo.edt.sonarq.ui.session.LayerTexts.OldText;

/** Gives the texts of the files as the analysis behind one list saw them. */
interface OldTexts
{
    /**
     * @return the identity of the analysis, or {@code null} when it is not known
     */
    String analysisId();

    /**
     * @return the project-relative paths of modules the list says nothing about although they exist, so that they have
     *     to be analysed live, never {@code null}
     */
    default Set<String> uncovered()
    {
        return Set.of();
    }

    /**
     * Reads a file as the analysis saw it. A renamed file is looked for at both paths, because nobody knows whether
     * the analysis already has the new one. Slow.
     *
     * @param path the current path, not {@code null}
     * @param change how the file was changed, or {@code null} when it was not
     * @param monitor cancels the work, not {@code null}
     * @return the text, never {@code null}
     * @throws SonarServerException if the thread was interrupted
     */
    OldText read(String path, LocalChange change, IProgressMonitor monitor) throws SonarServerException;
}
