/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.service.prefs.Preferences;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.localanalysis.BslUpdateChannel;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;

/** Tests for {@link WorkspaceHost} and {@link InstalledEngine}. */
public class WorkspaceHostTest
{
    private final Preferences preferences = InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);

    private Path folder;

    private IProject project;

    private WorkspaceHost host;

    @Before
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("sonarq-host").toRealPath();
        IWorkspace workspace = ResourcesPlugin.getWorkspace();
        project = workspace.getRoot().getProject("workspace-host-test");
        IProjectDescription description = workspace.newProjectDescription(project.getName());
        description.setLocationURI(folder.resolve("project").toUri());
        project.create(description, null);
        project.open(null);
        host = new WorkspaceHost(project, folder.resolve("project"), new ServerCaches(folder.resolve("cache")),
            new CheckStore(folder.resolve("checks")));
    }

    @After
    public void tearDown() throws Exception
    {
        preferences.remove(PreferenceConstants.PREF_AUTO_SYNC);
        preferences.remove(PreferenceConstants.PREF_AUTO_SYNC_MINUTES);
        preferences.remove(PreferenceConstants.PREF_WITHOUT_SERVER);
        preferences.remove(PreferenceConstants.PREF_TIMEOUT_SECONDS);
        preferences.remove(PreferenceConstants.PREF_CERTIFICATE_FILE);
        preferences.remove(PreferenceConstants.PREF_LIVE_ANALYSIS);
        preferences.remove(PreferenceConstants.PREF_DISABLED_BSL_DIAGNOSTICS);
        preferences.remove(PreferenceConstants.PREF_BSL_LS_PATH);
        preferences.node("withoutServer").removeNode();
        project.delete(true, true, null);
        TempDirectories.delete(folder);
    }

    @Test
    public void readsTheSettings()
    {
        assertEquals(new SessionSettings(null, false, true, 15 * 60_000L, BslUpdateChannel.STABLE, null, Set.of()),
            host.settings());

        preferences.putBoolean(PreferenceConstants.PREF_AUTO_SYNC, false);
        assertEquals(0, host.settings().refreshMillis());
        preferences.putBoolean(PreferenceConstants.PREF_AUTO_SYNC, true);
        preferences.putInt(PreferenceConstants.PREF_AUTO_SYNC_MINUTES, 5);
        preferences.putBoolean(PreferenceConstants.PREF_LIVE_ANALYSIS, false);
        preferences.put(PreferenceConstants.PREF_DISABLED_BSL_DIAGNOSTICS, "Typo, LineLength,");
        SessionSettings settings = host.settings();
        assertEquals(5 * 60_000L, settings.refreshMillis());
        assertFalse(settings.liveAnalysis());
        assertEquals(Set.of("Typo", "LineLength"), settings.disabledRules());
    }

    @Test
    public void onlyWhatTheRequestsDependOnMakesAnotherRevision()
    {
        Object first = host.revision();
        preferences.putBoolean(PreferenceConstants.PREF_LIVE_ANALYSIS, false);
        assertEquals(first, host.revision());
        preferences.putInt(PreferenceConstants.PREF_TIMEOUT_SECONDS,
            PreferenceConstants.DEFAULT_TIMEOUT_SECONDS + 1);
        Object second = host.revision();
        assertNotEquals(first, second);
        preferences.put(PreferenceConstants.PREF_CERTIFICATE_FILE, "company.pem");
        assertNotEquals(second, host.revision());
    }

    @Test
    public void theWorkWithoutAServerIsChosenForAProjectOrForAll()
    {
        host.storeWithoutServer(true);
        assertTrue(host.settings().withoutServer());
        host.storeWithoutServer(false);
        assertFalse(host.settings().withoutServer());
        preferences.putBoolean(PreferenceConstants.PREF_WITHOUT_SERVER, true);
        assertTrue(host.settings().withoutServer());
        host.storeWithoutServer(false);
        assertFalse("going back to the server counts for all", host.settings().withoutServer());
    }

    /** The address in the settings may change between reading it and reading the binding. */
    @Test
    public void aBindingFoundOnAnotherServerIsNotGiven() throws Exception
    {
        String server = "https://a.example.org";
        new ProjectBindingStore().saveAutomatic(project, server, "trade", "conf");
        try
        {
            assertEquals("trade", host.storedBinding(server).projectKey());
            assertFalse(host.storedBinding("https://b.example.org").isConfigured());
            assertFalse(host.storedBinding(null).isConfigured());
        }
        finally
        {
            preferences.node("automaticBindings").removeNode();
        }
    }

    @Test
    public void readsSavedTexts() throws Exception
    {
        assertEquals(Optional.empty(), host.read("a.bsl"));
        project.getFile("a.bsl").create("text".getBytes(), true, false, null);
        assertEquals(Optional.of("text"), host.read("a.bsl"));
    }

    @Test
    public void aCheckDependsOnTheRulesAndTheEngine() throws Exception
    {
        CheckConditions first = host.checkConditions();
        assertEquals(first, host.checkConditions());
        preferences.put(PreferenceConstants.PREF_DISABLED_BSL_DIAGNOSTICS, "Typo");
        CheckConditions second = host.checkConditions();
        assertNotEquals(first.rules(), second.rules());
        assertEquals(first.engine(), second.engine());

        Path configuration = folder.resolve("project").resolve(".bsl-language-server.json");
        Files.writeString(configuration, "{}");
        assertNotEquals(second.rules(), host.checkConditions().rules());

        Path executable = folder.resolve("engine");
        preferences.put(PreferenceConstants.PREF_BSL_LS_PATH, executable.toString());
        assertEquals("there is no such file", "", host.checkConditions().engine());
        Files.writeString(executable, "1");
        String engine = host.checkConditions().engine();
        Files.writeString(executable, "12");
        assertNotEquals(engine, host.checkConditions().engine());
    }

    @Test
    public void everyServerHasOneCache()
    {
        assertSame(host.cache("https://a.example.org"), host.cache("https://a.example.org"));
    }

    @Test
    public void theEngineOfTheSettingsHasToExist() throws Exception
    {
        InstalledEngine engine = new InstalledEngine(folder.resolve("state"));
        Path executable = folder.resolve("engine");
        SessionSettings settings =
            new SessionSettings(null, true, true, 0, BslUpdateChannel.FIXED, executable, Set.of());
        assertTrue("there is nothing to download", engine.isInstalled(settings));
        assertThrows(IOException.class, () -> engine.install(settings, new NullProgressMonitor()));
        Files.createFile(executable);
        assertEquals(executable, engine.install(settings, new NullProgressMonitor()));
    }

    @Test
    public void aLostMirrorIsMadeAgain() throws Exception
    {
        InstalledEngine engine = new InstalledEngine(folder.resolve("state"));
        Path source = Files.createDirectories(folder.resolve("src"));
        Files.createFile(source.resolve("Module.bsl"));
        EngineHost.Mirror mirror = engine.refreshMirror("p", source, () -> false);
        assertEquals(1, mirror.changes().created());
        assertFalse(engine.refreshMirror("p", source, () -> false).changes().any());

        TempDirectories.delete(mirror.root().getParent());
        assertThrows(IOException.class, () -> engine.refreshMirror("p", source, () -> false));
        assertEquals(1, engine.refreshMirror("p", source, () -> false).changes().created());
        assertNull(host.settings().executable());
    }
}
