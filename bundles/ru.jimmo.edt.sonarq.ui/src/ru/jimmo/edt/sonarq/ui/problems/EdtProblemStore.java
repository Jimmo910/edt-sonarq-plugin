/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.eclipse.core.resources.IProject;

/**
 * The problems of this plug-in in the store behind EDT's view "Configuration Problems". Those of EDT itself are neither
 * visible nor changed here. Every method may fail with an unchecked exception while EDT starts or closes a project.
 */
interface EdtProblemStore
{
    /** What can be done with a project now. */
    enum State
    {
        /** This version of EDT has no store this plug-in knows. That does not change until a restart. */
        UNSUPPORTED,
        /** EDT has not opened the project yet, or not any more. */
        CLOSED,
        /** EDT builds or checks the project. Problems may be removed, but not written. */
        BUSY,
        /** Everything is possible. */
        READY
    }

    /**
     * @param project the project, not {@code null}
     * @return its state, never {@code null}
     */
    State state(IProject project);

    /**
     * @param project the project, not {@code null}
     * @return the problems of this plug-in by project-relative path, never {@code null}
     */
    Map<String, List<EdtProblem>> read(IProject project);

    /**
     * Replaces the problems of this plug-in in some modules.
     *
     * @param project the project, not {@code null}
     * @param problems the new problems by project-relative path; an empty list removes the present ones, not
     *     {@code null}
     */
    void write(IProject project, Map<String, List<EdtProblem>> problems);

    /**
     * Removes all problems of this plug-in from a project.
     *
     * @param project the project, not {@code null}
     */
    void removeAll(IProject project);

    /**
     * @param listener gets every project with changed problems, those written here included, on a thread of EDT, not
     *     {@code null}
     */
    void addListener(Consumer<IProject> listener);

    /**
     * @param listener the listener to remove, not {@code null}
     */
    void removeListener(Consumer<IProject> listener);
}
