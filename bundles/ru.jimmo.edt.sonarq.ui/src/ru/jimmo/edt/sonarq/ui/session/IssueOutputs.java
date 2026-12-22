/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.concurrent.Executor;

import org.eclipse.core.resources.IProject;
import org.eclipse.swt.widgets.Display;

import ru.jimmo.edt.sonarq.ui.editors.AnnotationProjector;
import ru.jimmo.edt.sonarq.ui.editors.OpenEditors;
import ru.jimmo.edt.sonarq.ui.markers.MarkerOwnership;
import ru.jimmo.edt.sonarq.ui.markers.MarkerProjector;

/**
 * Shows the issues of a session as markers and, in open editors, as annotations. May be created and disposed in any
 * thread.
 */
final class IssueOutputs
{
    private final IProject project;

    private final MarkerProjector markers;

    /** {@code null} without a workbench. */
    private final Display display;

    /** Used in the UI thread only. */
    private AnnotationProjector annotations;

    /** Used in the UI thread only. */
    private boolean disposed;

    /**
     * Takes the markers of the project over.
     *
     * @param project the project, not {@code null}
     * @param session its session, not {@code null}
     * @param background runs the computations for the editors, not {@code null}
     * @param display the display of the workbench, or {@code null} without one
     */
    IssueOutputs(IProject project, ProjectSession session, Executor background, Display display)
    {
        this.project = project;
        this.display = display;
        MarkerOwnership.take(project);
        markers = new MarkerProjector(project);
        session.addProjector(markers);
        inUi(() ->
        {
            if (!disposed)
            {
                annotations =
                    AnnotationProjector.connect(project, markers, OpenEditors.getInstance(), background);
                session.addProjector(annotations);
            }
        });
    }

    /** Stops writing. The present markers stay. */
    void dispose()
    {
        markers.dispose();
        MarkerOwnership.release(project);
        inUi(() ->
        {
            disposed = true;
            if (annotations != null)
            {
                annotations.dispose();
                annotations = null;
            }
        });
    }

    private void inUi(Runnable task)
    {
        if (display == null || display.isDisposed())
        {
            return;
        }
        if (display.getThread() == Thread.currentThread())
        {
            task.run();
        }
        else
        {
            display.asyncExec(task);
        }
    }
}
