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
import ru.jimmo.edt.sonarq.ui.markers.MarkerProjector;
import ru.jimmo.edt.sonarq.ui.problems.EdtProblems;
import ru.jimmo.edt.sonarq.ui.problems.ProblemProjector;

/**
 * Shows the issues of a session as markers, in open editors as annotations and, if wanted, in EDT's own view. May be
 * created and disposed in any thread.
 */
final class IssueOutputs
{
    private final IProject project;

    private final ProjectSession session;

    private final MarkerProjector markers;

    private final EdtProblems edtProblems;

    /** {@code null} while the issues are not shown in EDT's own view. Guarded by {@code this}, as the flag. */
    private ProblemProjector problems;

    private boolean ended;

    /** {@code null} without a workbench. */
    private final Display display;

    /** Used in the UI thread only. */
    private AnnotationProjector annotations;

    /** Used in the UI thread only. */
    private boolean disposed;

    /**
     * Begins to show the issues of a session.
     *
     * @param project the project, not {@code null}
     * @param session its session, not {@code null}
     * @param edtProblems shows issues in EDT's own view, not {@code null}
     * @param background runs the computations for the editors, not {@code null}
     * @param display the display of the workbench, or {@code null} without one
     */
    IssueOutputs(IProject project, ProjectSession session, EdtProblems edtProblems, Executor background,
        Display display)
    {
        this.project = project;
        this.session = session;
        this.edtProblems = edtProblems;
        this.display = display;
        markers = new MarkerProjector(project);
        session.addProjector(markers);
        settingsChanged();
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

    /** Begins or ends to show the issues in EDT's own view when the user switched that on or off. */
    synchronized void settingsChanged()
    {
        boolean wanted = !ended && edtProblems.isWanted();
        if (wanted && problems == null)
        {
            problems = edtProblems.open(project);
            session.addProjector(problems);
        }
        else if (!wanted && problems != null)
        {
            session.removeProjector(problems);
            problems = null;
            edtProblems.close(project);
        }
    }

    /** Stops writing. The present markers stay, but nothing stays in EDT's own view. */
    void dispose()
    {
        synchronized (this)
        {
            ended = true;
            settingsChanged();
        }
        markers.dispose();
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
