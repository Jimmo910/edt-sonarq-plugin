/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import java.util.Arrays;
import java.util.List;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.osgi.service.prefs.BackingStoreException;

/**
 * Remembers across restarts in which projects this plug-in has written problems, so that EDT is asked about leftovers
 * only where there can be some.
 */
final class ProblemJournal
{
    private final IEclipsePreferences node;

    /**
     * @param node where to keep the names; nobody else may use it, not {@code null}
     */
    ProblemJournal(IEclipsePreferences node)
    {
        this.node = node;
    }

    /** Records a project before something is written. */
    synchronized void add(IProject project)
    {
        if (!contains(project))
        {
            node.putBoolean(project.getName(), true);
            flush();
        }
    }

    /** Forgets a project from which everything was removed. */
    synchronized void remove(String project)
    {
        if (node.getBoolean(project, false))
        {
            node.remove(project);
            flush();
        }
    }

    boolean contains(IProject project)
    {
        return node.getBoolean(project.getName(), false);
    }

    /**
     * @return the names of the recorded projects, never {@code null}
     */
    List<String> projects()
    {
        try
        {
            return Arrays.asList(node.keys());
        }
        catch (BackingStoreException e)
        {
            Platform.getLog(ProblemJournal.class).warn(e.getMessage(), e);
            return List.of();
        }
    }

    private void flush()
    {
        try
        {
            node.flush();
        }
        catch (BackingStoreException e)
        {
            Platform.getLog(ProblemJournal.class).warn(e.getMessage(), e);
        }
    }
}
