/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Map;
import java.util.Set;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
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
     * @return the modules that had another text already when the list came back from the disk, by the project-relative
     *     path. Their issues are at the places of the old text, so the two have to be compared from the beginning.
     *     Never {@code null}
     */
    default Map<String, Outdated> outdated()
    {
        return Map.of();
    }

    /**
     * @return the texts of open modules that were read together with the list, by the project-relative path, so that
     *     its issues are at the right places of an unsaved text at once. Never {@code null}
     */
    default Map<String, SourceText> ready()
    {
        return Map.of();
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

    /**
     * A module changed since the analysis.
     *
     * @param old the text the analysis saw, not {@code null}
     * @param present the text read when the list came back, not {@code null}
     */
    record Outdated(SourceText old, SourceText present)
    {
    }
}
