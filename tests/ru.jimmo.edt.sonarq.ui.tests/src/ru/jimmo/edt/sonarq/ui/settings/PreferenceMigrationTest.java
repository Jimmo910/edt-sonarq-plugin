/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.service.prefs.BackingStoreException;
import org.osgi.service.prefs.Preferences;

/** Tests for {@link PreferenceMigration} and {@link ServerlessWork}. */
public class PreferenceMigrationTest
{
    private Preferences node;

    @Before
    public void setUp()
    {
        node = InstanceScope.INSTANCE.getNode("ru.jimmo.edt.sonarq.ui.migration-test");
    }

    @After
    public void tearDown() throws BackingStoreException
    {
        node.removeNode();
    }

    @Test
    public void theLocalModeBecomesTheWorkWithoutAServer()
    {
        node.put("mode", "local");
        node.put("projectSessions", "true");
        PreferenceMigration.migrate(node);
        assertTrue(new ServerlessWork(node).isForAll());
        assertNull(node.get("mode", null));
        assertNull(node.get("projectSessions", null));
    }

    @Test
    public void theServerModeAndNewSettingsStay()
    {
        node.put("mode", "server");
        PreferenceMigration.migrate(node);
        assertFalse(new ServerlessWork(node).isForAll());
        assertNull(node.get(PreferenceConstants.PREF_SHOW_IN_EDITOR, null));

        node.putBoolean(PreferenceConstants.PREF_SHOW_MARKERS, false);
        PreferenceMigration.migrate(node);
        assertNull("the new page keeps the two apart", node.get(PreferenceConstants.PREF_SHOW_IN_EDITOR, null));
    }

    @Test
    public void whatTheUserSwitchedOffStaysOff()
    {
        node.put("mode", "server");
        node.putBoolean(PreferenceConstants.PREF_SHOW_MARKERS, false);
        PreferenceMigration.migrate(node);
        assertFalse("markers used to underline the code too",
            node.getBoolean(PreferenceConstants.PREF_SHOW_IN_EDITOR, true));
    }

    @Test
    public void theRefreshNobodySwitchedOffIsSwitchedOnOnce()
    {
        node.putBoolean(PreferenceConstants.PREF_AUTO_SYNC, false);
        PreferenceMigration.migrate(node);
        assertTrue("the old page stored it with every OK", node.getBoolean(PreferenceConstants.PREF_AUTO_SYNC, true));

        node.putBoolean(PreferenceConstants.PREF_AUTO_SYNC, false);
        PreferenceMigration.migrate(node);
        assertFalse("now it is a decision", node.getBoolean(PreferenceConstants.PREF_AUTO_SYNC, true));
    }

    @Test
    public void inANewWorkspaceTheFirstDecisionCounts()
    {
        PreferenceMigration.migrate(node);
        node.putBoolean(PreferenceConstants.PREF_AUTO_SYNC, false);
        PreferenceMigration.migrate(node);
        assertFalse(node.getBoolean(PreferenceConstants.PREF_AUTO_SYNC, true));
    }

    @Test
    public void theDecisionIsKeptForAProjectOrForAll()
    {
        ServerlessWork work = new ServerlessWork(node);
        work.choose("a", true);
        assertTrue(work.isFor("a"));
        assertFalse(work.isFor("b"));
        work.forgetProjects();
        assertFalse(work.isFor("a"));

        node.putBoolean(PreferenceConstants.PREF_WITHOUT_SERVER, true);
        assertTrue(work.isFor("b"));
        work.choose("a", false);
        assertFalse(work.isFor("b"));
    }
}
