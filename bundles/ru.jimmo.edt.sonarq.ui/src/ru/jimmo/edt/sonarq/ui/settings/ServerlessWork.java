/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.osgi.service.prefs.BackingStoreException;
import org.osgi.service.prefs.Preferences;

import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/**
 * The decision to work without a server: for the whole workspace in the settings, or for one project in the view.
 * Kept in the workspace. May be used in any thread.
 */
public final class ServerlessWork
{
    /** The node with the names of the projects used without a server. */
    private static final String NODE_PROJECTS = "withoutServer"; //$NON-NLS-1$

    private final Preferences node;

    /** Uses the settings of the workspace. */
    public ServerlessWork()
    {
        this(InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID));
    }

    /**
     * @param node the settings of the plug-in in the workspace, not {@code null}
     */
    ServerlessWork(Preferences node)
    {
        this.node = node;
    }

    /**
     * @return whether no project of the workspace uses a server
     */
    public boolean isForAll()
    {
        return node.getBoolean(PreferenceConstants.PREF_WITHOUT_SERVER, false);
    }

    /**
     * @param project the name of the project, not {@code null}
     * @return whether it is used without a server
     */
    public boolean isFor(String project)
    {
        return isForAll() || node.node(NODE_PROJECTS).getBoolean(project, false);
    }

    /**
     * Records the decision for one project. Going back to the server ends the work without one for the workspace too.
     *
     * @param project the name of the project, not {@code null}
     * @param withoutServer whether to use it without a server
     */
    public void choose(String project, boolean withoutServer)
    {
        Preferences projects = node.node(NODE_PROJECTS);
        if (withoutServer)
        {
            projects.putBoolean(project, true);
        }
        else
        {
            projects.remove(project);
            node.putBoolean(PreferenceConstants.PREF_WITHOUT_SERVER, false);
        }
        flush();
    }

    /** Forgets the decisions for single projects: they were made while there was no server. */
    public void forgetProjects()
    {
        try
        {
            node.node(NODE_PROJECTS).clear();
        }
        catch (BackingStoreException e)
        {
            log(e);
        }
        flush();
    }

    private void flush()
    {
        try
        {
            node.flush();
        }
        catch (BackingStoreException e)
        {
            // The decision is still good until the next start.
            log(e);
        }
    }

    private static void log(BackingStoreException e)
    {
        Platform.getLog(ServerlessWork.class).error(e.getMessage(), e);
    }
}
