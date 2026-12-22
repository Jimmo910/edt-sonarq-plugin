/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import org.eclipse.core.runtime.preferences.AbstractPreferenceInitializer;
import org.eclipse.core.runtime.preferences.DefaultScope;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;

import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchMode;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/** Initializes default preference values. */
public class PreferenceInitializer extends AbstractPreferenceInitializer
{
    @Override
    public void initializeDefaultPreferences()
    {
        IEclipsePreferences node = DefaultScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);
        node.put(PreferenceConstants.PREF_SERVER_URL, ""); //$NON-NLS-1$
        node.putInt(PreferenceConstants.PREF_TIMEOUT_SECONDS, PreferenceConstants.DEFAULT_TIMEOUT_SECONDS);
        node.put(PreferenceConstants.PREF_CERTIFICATE_FILE, ""); //$NON-NLS-1$
        node.putBoolean(PreferenceConstants.PREF_WITHOUT_SERVER, false);
        node.put(PreferenceConstants.PREF_BSL_LS_PATH, ""); //$NON-NLS-1$
        node.put(PreferenceConstants.PREF_LAUNCH_MODE, AnalysisLaunchMode.LOCAL_AUTO.name());
        node.put(PreferenceConstants.PREF_SCANNER_PATH, ""); //$NON-NLS-1$
        node.put(PreferenceConstants.PREF_CI_URL, ""); //$NON-NLS-1$
        node.put(PreferenceConstants.PREF_EXTRA_ARGS, ""); //$NON-NLS-1$
        node.putBoolean(PreferenceConstants.PREF_SHOW_IN_EDITOR, true);
        node.putBoolean(PreferenceConstants.PREF_SHOW_MARKERS, true);
        node.putBoolean(PreferenceConstants.PREF_AUTO_SYNC, true);
        node.putInt(PreferenceConstants.PREF_AUTO_SYNC_MINUTES, PreferenceConstants.DEFAULT_AUTO_SYNC_MINUTES);
        node.putBoolean(PreferenceConstants.PREF_LIVE_ANALYSIS, true);
        node.put(PreferenceConstants.PREF_DISABLED_BSL_DIAGNOSTICS, ""); //$NON-NLS-1$
        node.putInt(PreferenceConstants.PREF_BSL_LS_MAX_HEAP_GB, PreferenceConstants.DEFAULT_BSL_LS_MAX_HEAP_GB);
        node.put(PreferenceConstants.PREF_BSL_LS_UPDATE_CHANNEL,
            PreferenceConstants.DEFAULT_BSL_LS_UPDATE_CHANNEL);
    }
}
