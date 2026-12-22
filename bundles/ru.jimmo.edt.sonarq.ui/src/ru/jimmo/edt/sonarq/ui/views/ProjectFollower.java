/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.Collection;
import java.util.Objects;

/**
 * Decides which project the issues view shows: the one of the module the user works in or of the last selection in the
 * navigator, whatever came last. A project chosen in the view itself stays until another module of another project is
 * activated. Only projects with sessions are told here, so the view never jumps to anything else.
 *
 * @param <P> the type of a project
 */
final class ProjectFollower<P>
{
    private P project;

    /** Whether the user chose the project in the view. */
    private boolean chosen;

    /** The module activated last, by any identity, {@code null} before the first one. */
    private Object module;

    /**
     * @return the project to show, or {@code null} when there is none
     */
    P project()
    {
        return project;
    }

    /**
     * Records that the user works in a module.
     *
     * @param owner its project, not {@code null}
     * @param activated the module, not {@code null}
     */
    void moduleActivated(P owner, Object activated)
    {
        // Going back to the editor that was active during the choice is not a wish to see its project.
        boolean same = activated.equals(module);
        module = activated;
        if (!chosen || !same && !owner.equals(project))
        {
            show(owner);
        }
    }

    /**
     * Records a selection in the navigator.
     *
     * @param selected the project, not {@code null}
     */
    void projectSelected(P selected)
    {
        if (!chosen)
        {
            show(selected);
        }
    }

    /**
     * Records a choice in the view.
     *
     * @param newProject the project, not {@code null}
     */
    void choose(P newProject)
    {
        project = Objects.requireNonNull(newProject);
        chosen = true;
    }

    /**
     * Leads to a project whatever was chosen before.
     *
     * @param newProject the project, not {@code null}
     */
    void show(P newProject)
    {
        project = Objects.requireNonNull(newProject);
        chosen = false;
    }

    /**
     * Forgets a project that was closed or deleted.
     *
     * @param available the projects that can be shown, not {@code null}
     */
    void retain(Collection<P> available)
    {
        if (project != null && !available.contains(project))
        {
            project = null;
            chosen = false;
        }
    }
}
