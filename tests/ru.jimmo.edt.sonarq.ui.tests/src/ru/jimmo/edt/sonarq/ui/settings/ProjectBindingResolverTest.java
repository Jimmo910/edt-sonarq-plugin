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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.StoredConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.service.prefs.Preferences;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.binding.BindingConfidence;
import ru.jimmo.edt.sonarq.core.binding.BindingEvidence;
import ru.jimmo.edt.sonarq.core.binding.FakeBindingClient;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/** Tests for {@link ProjectBindingResolver} and the automatic bindings of {@link ProjectBindingStore}. */
public class ProjectBindingResolverTest
{
    private static final String URL = "https://sonar.example.org/ctx";

    private static final String OTHER_URL = "https://other.example.org";

    private static final String FILE = "src/a.bsl";

    private final ProjectBindingStore store = new ProjectBindingStore();

    private final FakeBindingClient client = new FakeBindingClient();

    private IProject project;

    private Path folder;

    private String savedUrl;

    @Before
    public void setUp() throws Exception
    {
        // Not in the workspace, which may be inside the git repository of the build.
        folder = Files.createTempDirectory("sonarq-resolver-test");
        IWorkspace workspace = ResourcesPlugin.getWorkspace();
        project = workspace.getRoot().getProject("Торговля");
        IProjectDescription description = workspace.newProjectDescription(project.getName());
        description.setLocationURI(folder.toUri());
        project.create(description, new NullProgressMonitor());
        project.open(new NullProgressMonitor());
        Files.createDirectories(folder.resolve("src"));
        Files.createFile(folder.resolve(FILE));
        savedUrl = preferences().get(PreferenceConstants.PREF_SERVER_URL, null);
        preferences().put(PreferenceConstants.PREF_SERVER_URL, URL + "/");
    }

    @After
    public void tearDown() throws Exception
    {
        if (savedUrl == null)
        {
            preferences().remove(PreferenceConstants.PREF_SERVER_URL);
        }
        else
        {
            preferences().put(PreferenceConstants.PREF_SERVER_URL, savedUrl);
        }
        preferences().node("automaticBindings").removeNode();
        preferences().flush();
        project.delete(true, true, new NullProgressMonitor());
        TempDirectories.delete(folder);
    }

    private static Preferences preferences()
    {
        return InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);
    }

    private BindingResolution resolve(String url) throws Exception
    {
        return new ProjectBindingResolver(client, url).resolve(project, new NullProgressMonitor());
    }

    private boolean hasProjectSettings()
    {
        return Files.exists(folder.resolve(".settings").resolve(SonarqPlugin.PLUGIN_ID + ".prefs"));
    }

    @Test
    public void aFoundBindingIsRememberedOutsideTheProject() throws Exception
    {
        makeRepository();
        client.project("k1", "trade", FILE).bound("k1", "https://git.example.org/group/trade");

        BindingResolution found = resolve(URL);

        assertEquals(BindingResolution.Source.FOUND, found.source());
        assertEquals("k1", found.binding().projectKey());
        assertEquals(BindingConfidence.CONFIRMED, found.proposal().confidence());
        assertFalse(hasProjectSettings());
        assertEquals("k1", store.load(project).projectKey());
        assertFalse(store.loadExplicit(project).isConfigured());

        BindingResolution again = resolve(URL);
        assertEquals(BindingResolution.Source.WORKSPACE, again.source());
        assertEquals("k1", again.binding().projectKey());
        assertNull(again.proposal());
        assertEquals(1, client.searches.size());
    }

    private void makeRepository() throws Exception
    {
        try (Git git = Git.init().setDirectory(folder.toFile()).call())
        {
            StoredConfig config = git.getRepository().getConfig();
            config.setString("remote", "origin", "url", "git@git.example.org:group/trade.git");
            config.save();
        }
    }

    /** Projects made from one standard configuration have the same files. */
    @Test
    public void aProjectWithTheSameNameWaitsForTheUser() throws Exception
    {
        client.project("k1", "Торговля", FILE);
        BindingResolution result = resolve(URL);
        assertEquals(BindingResolution.Source.UNRESOLVED, result.source());
        assertFalse(result.binding().isConfigured());
        assertEquals(BindingEvidence.NAME, result.proposal().evidence());
        assertEquals("k1", result.proposal().projectKey());
        assertTrue(result.proposal().prefixCheck().passed());
        assertFalse(store.load(project).isConfigured());
    }

    @Test
    public void anUnverifiedPrefixIsUsedButNotRemembered() throws Exception
    {
        makeRepository();
        client.project("k1", "trade").bound("k1", "https://git.example.org/group/trade");
        BindingResolution result = resolve(URL);
        assertEquals(BindingResolution.Source.FOUND, result.source());
        assertEquals("k1", result.binding().projectKey());
        assertFalse(store.load(project).isConfigured());
    }

    @Test
    public void anUncertainResultIsNotRemembered() throws Exception
    {
        client.project("k1", "Торговля_old", FILE);
        BindingResolution result = resolve(URL);
        assertEquals(BindingResolution.Source.UNRESOLVED, result.source());
        assertFalse(result.binding().isConfigured());
        assertEquals(1, result.proposal().candidates().size());
        assertFalse(store.load(project).isConfigured());
    }

    @Test
    public void theProjectSettingWins() throws Exception
    {
        store.saveAutomatic(project, URL, "automatic", "a");
        store.save(project, new ProjectBinding("explicit", "", "b"));
        assertEquals("explicit", store.load(project).projectKey());
        BindingResolution result = resolve(URL);
        assertEquals(BindingResolution.Source.PROJECT, result.source());
        assertEquals("b", result.binding().pathPrefix());
        assertTrue(client.searches.isEmpty());
    }

    @Test
    public void anAutomaticBindingBelongsToItsServer() throws Exception
    {
        store.saveAutomatic(project, OTHER_URL, "other", "");
        assertFalse(store.load(project).isConfigured());
        assertEquals(BindingResolution.Source.UNRESOLVED, resolve(URL).source());
        assertEquals("other", resolve(OTHER_URL).binding().projectKey());
    }

    @Test
    public void anAutomaticBindingKeepsTheOtherProjectSettings() throws Exception
    {
        store.save(project, new ProjectBinding("", "release", "", "main", List.of("Продажи")));
        store.saveAutomatic(project, URL, "k1", "conf");
        assertEquals(new ProjectBinding("k1", "release", "conf", "main", List.of("Продажи")), store.load(project));
    }

    @Test
    public void anAutomaticBindingBelongsToItsFolder() throws Exception
    {
        store.saveAutomatic(project, URL, "k1", "");
        preferences().node("automaticBindings").node(project.getName())
            .node(preferences().node("automaticBindings").node(project.getName()).childrenNames()[0])
            .put("location", "/another/folder");
        assertFalse(store.load(project).isConfigured());
    }

    @Test
    public void theAutomaticBindingIsStoredOnDisk() throws Exception
    {
        store.saveAutomatic(project, URL, "k1", "Расширения/Торг");
        preferences().sync();
        assertEquals("Расширения/Торг", store.load(project).pathPrefix());
    }

    @Test
    public void withoutAServerThereIsNoAutomaticBinding() throws Exception
    {
        store.saveAutomatic(project, URL, "k1", "");
        preferences().remove(PreferenceConstants.PREF_SERVER_URL);
        assertFalse(store.load(project).isConfigured());
    }
}
