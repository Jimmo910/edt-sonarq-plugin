/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.jobs.Job;

import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.views.IssueEntry;

/**
 * The issues {@link IssueMarkerSynchronizer} could not write because their file has unsaved changes. They are
 * written by a job as soon as the file is saved or its changes are dropped.
 */
final class WaitingIssues
{
    /** The issues waiting for the editors of the workbench. */
    static final WaitingIssues INSTANCE = new WaitingIssues(UnsavedFiles.getInstance());

    private final UnsavedFiles unsaved;

    private final Map<IFile, Waiting> files = new ConcurrentHashMap<>();

    /**
     * @param unsaved the files with unsaved changes, not {@code null}
     */
    WaitingIssues(UnsavedFiles unsaved)
    {
        this.unsaved = unsaved;
        unsaved.addListener(this::write);
    }

    /**
     * @return the files with unsaved changes, never {@code null}
     */
    UnsavedFiles unsaved()
    {
        return unsaved;
    }

    /**
     * Replaces everything that waits in a project.
     *
     * @param project the project, not {@code null}
     * @param waiting the issues by file, not {@code null}
     */
    void replace(IProject project, Map<IFile, Waiting> waiting)
    {
        files.keySet().removeIf(file -> project.equals(file.getProject()));
        files.putAll(waiting);
        // A file saved in the meantime does not report itself again.
        waiting.keySet().stream().filter(file -> !unsaved.contains(file)).forEach(this::write);
    }

    /**
     * @param file the file, not {@code null}
     * @return what waits for the file, or {@code null}
     */
    Waiting get(IFile file)
    {
        return files.get(file);
    }

    /**
     * @param file the file that does not wait any more, not {@code null}
     */
    void remove(IFile file)
    {
        files.remove(file);
    }

    /** Forgets everything. */
    void clear()
    {
        files.clear();
    }

    private void write(IFile file)
    {
        if (!files.containsKey(file))
        {
            return;
        }
        Job job = Job.create(Messages.MarkerSyncJob_Name, monitor ->
        {
            try
            {
                new IssueMarkerSynchronizer(this).syncWaiting(file);
            }
            catch (CoreException e)
            {
                Platform.getLog(WaitingIssues.class).warn(e.getMessage(), e);
            }
        });
        job.setRule(file.getProject());
        job.setSystem(true);
        job.schedule();
    }

    /**
     * The issues of one file.
     *
     * @param entries the issues, none when the markers of the file have to go
     * @param stamp the modification stamp of the saved text the issues belong to
     */
    record Waiting(List<IssueEntry> entries, long stamp)
    {
    }
}
