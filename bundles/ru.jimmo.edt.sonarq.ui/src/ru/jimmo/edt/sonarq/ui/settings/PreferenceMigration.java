/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import org.eclipse.core.runtime.Platform;
import org.osgi.service.prefs.BackingStoreException;
import org.osgi.service.prefs.Preferences;

/** Brings the settings stored by earlier versions into the present form. */
public final class PreferenceMigration
{
    /** The choice between the server and the local analysis. */
    private static final String OLD_MODE = "mode"; //$NON-NLS-1$

    private static final String OLD_MODE_LOCAL = "local"; //$NON-NLS-1$

    /** Turned on the project sessions, which are always on now. */
    private static final String OLD_SESSIONS = "projectSessions"; //$NON-NLS-1$

    private PreferenceMigration()
    {
    }

    /**
     * Changes what is stored in the old form; does nothing when there is none.
     *
     * <ul>
     * <li>The local mode becomes the work without a server for the workspace.</li>
     * <li>Markers that were switched off used to mean that nothing is shown in the editor either.</li>
     * </ul>
     * Everything else that is stored, the automatic refresh among it, stays as the user left it.
     *
     * @param node the settings of the plug-in in the workspace, not {@code null}
     */
    public static void migrate(Preferences node)
    {
        String mode = node.get(OLD_MODE, null);
        if (mode == null && node.get(OLD_SESSIONS, null) == null)
        {
            return;
        }
        if (OLD_MODE_LOCAL.equals(mode))
        {
            node.putBoolean(PreferenceConstants.PREF_WITHOUT_SERVER, true);
        }
        if (mode != null && !node.getBoolean(PreferenceConstants.PREF_SHOW_MARKERS, true)
            && node.get(PreferenceConstants.PREF_SHOW_IN_EDITOR, null) == null)
        {
            node.putBoolean(PreferenceConstants.PREF_SHOW_IN_EDITOR, false);
        }
        node.remove(OLD_MODE);
        node.remove(OLD_SESSIONS);
        try
        {
            node.flush();
        }
        catch (BackingStoreException e)
        {
            // Done again after the next start.
            Platform.getLog(PreferenceMigration.class).error(e.getMessage(), e);
        }
    }
}
