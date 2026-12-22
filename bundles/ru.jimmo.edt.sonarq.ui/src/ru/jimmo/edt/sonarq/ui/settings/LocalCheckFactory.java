/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IPreferencesService;

import ru.jimmo.edt.sonarq.core.localanalysis.BslConfigWriter;
import ru.jimmo.edt.sonarq.core.localanalysis.LocalIssueProvider;
import ru.jimmo.edt.sonarq.core.localanalysis.ProcessAnalyzeRunner;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/** Prepares the check of a whole project on this computer from the settings. */
public final class LocalCheckFactory
{
    private final IPreferencesService service = Platform.getPreferencesService();

    /**
     * Writes the configuration of the language server and creates the check.
     *
     * @param projectName the name of the workspace project; the components of the found issues begin with it, not
     *     {@code null}
     * @param folder the folder of the project, not {@code null}
     * @param scope the settings of the project: the base branch and the subsystems limit the check, not {@code null}
     * @param stateFolder the folder for the engine, the configuration and the report, not {@code null}
     * @return the check, never {@code null}
     */
    public LocalIssueProvider create(String projectName, Path folder, ProjectBinding scope, Path stateFolder)
    {
        String executable = string(PreferenceConstants.PREF_BSL_LS_PATH).trim();
        int maxHeapGb = Math.max(1, service.getInt(SonarqPlugin.PLUGIN_ID,
            PreferenceConstants.PREF_BSL_LS_MAX_HEAP_GB, PreferenceConstants.DEFAULT_BSL_LS_MAX_HEAP_GB, null));
        return new LocalIssueProvider(projectName, folder, stateFolder,
            executable.isEmpty() ? null : Path.of(executable),
            configuration(stateFolder, projectName, scope.subsystems()), scope.baseBranch(), maxHeapGb,
            PreferenceConstants.channelFromPreference(string(PreferenceConstants.PREF_BSL_LS_UPDATE_CHANNEL)),
            new ProcessAnalyzeRunner(maxHeapGb));
    }

    private String string(String key)
    {
        return service.getString(SonarqPlugin.PLUGIN_ID, key, "", null); //$NON-NLS-1$
    }

    /**
     * Writes the disabled rules and the subsystems for the language server, a file of its own for every project.
     *
     * @return the file, or {@code null} when nothing is limited or it cannot be written; the check then runs with all
     *     rules on all files
     */
    private Path configuration(Path stateFolder, String projectName, Collection<String> subsystems)
    {
        Set<String> disabled = new HashSet<>();
        for (String key : string(PreferenceConstants.PREF_DISABLED_BSL_DIAGNOSTICS).split(",")) //$NON-NLS-1$
        {
            if (!key.isBlank())
            {
                disabled.add(key.trim());
            }
        }
        try
        {
            return BslConfigWriter.write(stateFolder, projectName, disabled, subsystems);
        }
        catch (IOException e)
        {
            Platform.getLog(LocalCheckFactory.class).error(e.getMessage(), e);
            return null;
        }
    }
}
