/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.eclipse.core.resources.IProject;

/**
 * Tells which projects have their markers written by a {@link MarkerProjector}. {@link MarkerSyncJob}, which replaces
 * all markers of a project, leaves such projects alone, so that the two never undo each other's work.
 *
 * <p>All methods may be called from any thread.
 */
public final class MarkerOwnership
{
    private static final Set<IProject> TAKEN = ConcurrentHashMap.newKeySet();

    private MarkerOwnership()
    {
    }

    /**
     * Takes the markers of a project over. To be called before the projector gets its first issues.
     *
     * @param project the project, not {@code null}
     */
    public static void take(IProject project)
    {
        TAKEN.add(project);
        WaitingIssues.INSTANCE.replace(project, Map.of());
    }

    /**
     * Gives the markers of a project back.
     *
     * @param project the project, not {@code null}
     */
    public static void release(IProject project)
    {
        TAKEN.remove(project);
    }

    /**
     * @param project the project, not {@code null}
     * @return whether its markers are taken over
     */
    public static boolean isTaken(IProject project)
    {
        return TAKEN.contains(project);
    }
}
