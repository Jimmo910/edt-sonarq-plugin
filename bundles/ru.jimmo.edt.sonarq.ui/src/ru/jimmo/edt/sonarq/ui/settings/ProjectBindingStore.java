/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ProjectScope;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.osgi.service.prefs.BackingStoreException;
import org.osgi.service.prefs.Preferences;

import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/**
 * Persists the SonarQube binding of an EDT project.
 *
 * <p>The binding the user sets on the property page is stored in the project, where it is shared through git.
 * A binding found automatically is stored in the workspace, so that it does not change the user's repository,
 * and separately for each server.
 */
public final class ProjectBindingStore
{
    private static final String KEY_PROJECT_KEY = "projectKey"; //$NON-NLS-1$

    private static final String KEY_BRANCH = "branch"; //$NON-NLS-1$

    private static final String KEY_PATH_PREFIX = "pathPrefix"; //$NON-NLS-1$

    private static final String KEY_BASE_BRANCH = "baseBranch"; //$NON-NLS-1$

    private static final String KEY_SUBSYSTEMS = "subsystems"; //$NON-NLS-1$

    private static final String KEY_LOCATION = "location"; //$NON-NLS-1$

    private static final String NODE_AUTOMATIC = "automaticBindings"; //$NON-NLS-1$

    /**
     * Loads the SonarQube binding of a project: the one set in the project, otherwise the one found
     * automatically on the configured server.
     *
     * @param project the EDT project, not {@code null}
     * @return the binding, {@link ProjectBinding#isConfigured() not configured} when none is stored
     */
    public ProjectBinding load(IProject project)
    {
        return load(project, new SonarConnectionFactory().baseUrl().orElse(null));
    }

    /**
     * Loads the binding for a given server: the one set in the project, otherwise the one found there automatically.
     *
     * @param project the EDT project, not {@code null}
     * @param serverUrl the address of the server, or {@code null} for none
     * @return the binding, {@link ProjectBinding#isConfigured() not configured} when none is stored
     */
    public ProjectBinding load(IProject project, String serverUrl)
    {
        ProjectBinding explicit = loadExplicit(project);
        if (explicit.isConfigured() || serverUrl == null)
        {
            return explicit;
        }
        return loadAutomatic(project, serverUrl).orElse(explicit);
    }

    /**
     * Loads the binding found automatically, together with the other settings of the project.
     *
     * @param project the EDT project, not {@code null}
     * @param serverUrl the server the binding was found on, not {@code null}
     * @return the binding, or empty when none is stored for this server and this project location
     */
    public Optional<ProjectBinding> loadAutomatic(IProject project, String serverUrl)
    {
        Preferences root = InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);
        String path = automaticNodePath(project, serverUrl);
        try
        {
            if (!root.nodeExists(path))
            {
                return Optional.empty();
            }
        }
        catch (BackingStoreException e)
        {
            SonarqPlugin.getInstance().getLog().error(e.getMessage(), e);
            return Optional.empty();
        }
        Preferences node = root.node(path);
        String projectKey = node.get(KEY_PROJECT_KEY, ""); //$NON-NLS-1$
        // Another project may have got the name of a deleted one.
        if (projectKey.isEmpty() || !node.get(KEY_LOCATION, "").equals(location(project))) //$NON-NLS-1$
        {
            return Optional.empty();
        }
        return Optional.of(
            loadExplicit(project).withProject(projectKey, node.get(KEY_PATH_PREFIX, ""))); //$NON-NLS-1$
    }

    /**
     * Saves a binding found automatically. Nothing is written to the project.
     *
     * @param project the EDT project, not {@code null}
     * @param serverUrl the server the binding was found on, not {@code null}
     * @param projectKey the SonarQube project key, not {@code null}
     * @param pathPrefix the verified path prefix, not {@code null}
     * @throws BackingStoreException when the preferences cannot be flushed
     */
    public void saveAutomatic(IProject project, String serverUrl, String projectKey, String pathPrefix)
        throws BackingStoreException
    {
        Preferences node =
            InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID).node(automaticNodePath(project, serverUrl));
        node.put(KEY_PROJECT_KEY, projectKey);
        node.put(KEY_PATH_PREFIX, pathPrefix);
        node.put(KEY_LOCATION, location(project));
        node.flush();
    }

    private static String automaticNodePath(IProject project, String serverUrl)
    {
        // A slash separates nodes, so the URL has to be encoded; a project name cannot contain one.
        return NODE_AUTOMATIC + '/' + project.getName() + '/'
            + URLEncoder.encode(serverUrl, StandardCharsets.UTF_8);
    }

    private static String location(IProject project)
    {
        return project.getLocation() == null ? "" : project.getLocation().toString(); //$NON-NLS-1$
    }

    /**
     * Loads the binding stored in the project itself.
     *
     * @param project the EDT project, not {@code null}
     * @return the binding, {@link ProjectBinding#isConfigured() not configured} when none is stored
     */
    public ProjectBinding loadExplicit(IProject project)
    {
        IEclipsePreferences node = new ProjectScope(project).getNode(SonarqPlugin.PLUGIN_ID);
        String projectKey = node.get(KEY_PROJECT_KEY, ""); //$NON-NLS-1$
        String branchOverride = node.get(KEY_BRANCH, ""); //$NON-NLS-1$
        String pathPrefix = node.get(KEY_PATH_PREFIX, ""); //$NON-NLS-1$
        String baseBranch = node.get(KEY_BASE_BRANCH, ""); //$NON-NLS-1$
        String subsystemsRaw = node.get(KEY_SUBSYSTEMS, ""); //$NON-NLS-1$
        List<String> subsystems = splitSubsystems(subsystemsRaw);
        return new ProjectBinding(projectKey, branchOverride, pathPrefix, baseBranch, subsystems);
    }

    /**
     * Saves the SonarQube binding in the project itself.
     *
     * @param project the EDT project, not {@code null}
     * @param binding the binding to store, not {@code null}
     * @throws BackingStoreException when the preferences cannot be flushed
     */
    public void save(IProject project, ProjectBinding binding) throws BackingStoreException
    {
        IEclipsePreferences node = new ProjectScope(project).getNode(SonarqPlugin.PLUGIN_ID);
        node.put(KEY_PROJECT_KEY, binding.projectKey());
        node.put(KEY_BRANCH, binding.branchOverride());
        node.put(KEY_PATH_PREFIX, binding.pathPrefix());
        node.put(KEY_BASE_BRANCH, binding.baseBranch());
        node.put(KEY_SUBSYSTEMS, String.join("\n", binding.subsystems())); //$NON-NLS-1$
        node.flush();
    }

    /**
     * Splits a stored newline-separated subsystem list, dropping blank entries.
     *
     * @param raw the stored value, not {@code null}
     * @return the subsystem names, never {@code null}
     */
    private static List<String> splitSubsystems(String raw)
    {
        List<String> names = new ArrayList<>();
        for (String name : raw.split("\n")) //$NON-NLS-1$
        {
            String trimmed = name.trim();
            if (!trimmed.isEmpty())
            {
                names.add(trimmed);
            }
        }
        return names;
    }
}
