/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.service.prefs.Preferences;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.localanalysis.BslUpdateChannel;
import ru.jimmo.edt.sonarq.core.localanalysis.LocalIssueProvider;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/** Tests for {@link LocalCheckFactory}. */
public class LocalCheckFactoryTest
{
    private static final ProjectBinding NO_SCOPE = new ProjectBinding("server:key", "", "conf");

    private final Preferences node = InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);

    private Path folder;

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("sonarq-check").toRealPath();
    }

    @After
    public void tearDown()
    {
        node.remove(PreferenceConstants.PREF_DISABLED_BSL_DIAGNOSTICS);
        node.remove(PreferenceConstants.PREF_BSL_LS_MAX_HEAP_GB);
        node.remove(PreferenceConstants.PREF_BSL_LS_UPDATE_CHANNEL);
        TempDirectories.delete(folder);
    }

    private LocalIssueProvider create(ProjectBinding scope)
    {
        return new LocalCheckFactory().create("Trade", folder, scope, folder);
    }

    @Test
    public void nothingIsLimitedByDefault()
    {
        LocalIssueProvider check = create(NO_SCOPE);
        assertEquals("the key of the server says nothing here", "Trade", check.projectKey());
        assertNull(check.configPath());
        assertEquals(4, check.maxHeapGb());
        assertEquals(BslUpdateChannel.STABLE, check.channel());
    }

    @Test
    public void theSettingsReachTheCheck()
    {
        node.putInt(PreferenceConstants.PREF_BSL_LS_MAX_HEAP_GB, 12);
        node.put(PreferenceConstants.PREF_BSL_LS_UPDATE_CHANNEL, PreferenceConstants.UPDATE_CHANNEL_FIXED);
        assertEquals(12, create(NO_SCOPE).maxHeapGb());
        assertEquals(BslUpdateChannel.FIXED, create(NO_SCOPE).channel());
        node.putInt(PreferenceConstants.PREF_BSL_LS_MAX_HEAP_GB, 0);
        assertEquals(1, create(NO_SCOPE).maxHeapGb());
    }

    @Test
    public void disabledRulesAndSubsystemsAreWrittenForTheEngine() throws IOException
    {
        node.put(PreferenceConstants.PREF_DISABLED_BSL_DIAGNOSTICS, "MethodSize, Typo");
        LocalIssueProvider check =
            create(new ProjectBinding("server:key", "", "conf", "", List.of("Sales")));
        String text = Files.readString(check.configPath());
        JsonObject parameters = JsonParser.parseString(text).getAsJsonObject().getAsJsonObject("diagnostics")
            .getAsJsonObject("parameters");
        assertEquals(2, parameters.size());
        assertFalse(parameters.get("MethodSize").getAsBoolean());
        assertTrue(text, text.contains("Sales"));
    }
}
