/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IPreferencesService;
import org.junit.Test;

import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/** Tests for {@link PreferenceInitializer}. */
public class PreferenceDefaultsTest
{
    @Test
    public void defaultsAreInitialized()
    {
        IPreferencesService service = Platform.getPreferencesService();
        assertEquals("server",
            service.getString(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_MODE, null, null));
        assertEquals("",
            service.getString(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_BSL_LS_PATH, null, null));
        assertEquals(30,
            service.getInt(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_TIMEOUT_SECONDS, -1, null));
        assertEquals("LOCAL_AUTO",
            service.getString(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_LAUNCH_MODE, null, null));
        assertTrue(
            service.getBoolean(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_SHOW_MARKERS, false, null));
        assertFalse(
            service.getBoolean(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_AUTO_SYNC, true, null));
        assertTrue(
            service.getBoolean(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_LIVE_ANALYSIS, false, null));
        assertFalse("no view shows the sessions yet",
            service.getBoolean(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_PROJECT_SESSIONS, true, null));
        assertEquals(15,
            service.getInt(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_AUTO_SYNC_MINUTES, -1, null));
        assertEquals("",
            service.getString(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_DISABLED_BSL_DIAGNOSTICS, null,
                null));
        assertEquals("4",
            service.getString(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_BSL_LS_MAX_HEAP_GB, null, null));
        assertEquals("stable",
            service.getString(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_BSL_LS_UPDATE_CHANNEL, null, null));
    }
}
