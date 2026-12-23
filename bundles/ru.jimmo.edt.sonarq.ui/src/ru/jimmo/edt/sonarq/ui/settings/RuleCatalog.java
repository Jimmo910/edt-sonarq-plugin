/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.analysis.TimeoutDownloads;
import ru.jimmo.edt.sonarq.core.localanalysis.BslServerInstaller;
import ru.jimmo.edt.sonarq.core.localanalysis.BslUpdateChannel;
import ru.jimmo.edt.sonarq.core.localanalysis.DiagnosticsCatalog;
import ru.jimmo.edt.sonarq.core.localanalysis.ProcessAnalyzeRunner;
import ru.jimmo.edt.sonarq.core.localanalysis.SarifParser;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/** The names and descriptions of the rules, which the downloaded language server tells about itself. */
public final class RuleCatalog
{
    private static final String SOURCES_PREFIX = "sonarq-bsl-checks-src"; //$NON-NLS-1$

    private static final String REPORT_PREFIX = "sonarq-bsl-checks-report"; //$NON-NLS-1$

    private static final String PROJECT_KEY = "bsl-checks-catalog"; //$NON-NLS-1$

    private RuleCatalog()
    {
    }

    /**
     * @param stateFolder the folder for the state of the plug-in, not {@code null}
     * @return the catalogue fetched last, empty when there is none, never {@code null}
     */
    public static List<DiagnosticsCatalog.Entry> load(Path stateFolder)
    {
        return DiagnosticsCatalog.load(stateFolder.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME));
    }

    /**
     * @param stateFolder the folder for the state of the plug-in, not {@code null}
     * @return the catalogue fetched last and whether this version of the plug-in or one like it wrote it, never
     *     {@code null}
     */
    public static DiagnosticsCatalog.Kept read(Path stateFolder)
    {
        return DiagnosticsCatalog.read(stateFolder.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME));
    }

    /**
     * Installs the language server if it is not there, lets it analyse an empty folder, because its report lists all
     * rules, and stores the catalogue. Slow.
     *
     * @param stateFolder the folder for the state of the plug-in, not {@code null}
     * @param monitor cancels the work, not {@code null}
     * @return the entries, never {@code null}
     * @throws IOException if the server cannot be installed or run
     * @throws InterruptedException if the thread is interrupted
     */
    public static List<DiagnosticsCatalog.Entry> fetch(Path stateFolder, IProgressMonitor monitor)
        throws IOException, InterruptedException
    {
        Path sources = null;
        Path reports = null;
        try
        {
            BslUpdateChannel channel = PreferenceConstants.channelFromPreference(
                Platform.getPreferencesService().getString(SonarqPlugin.PLUGIN_ID,
                    PreferenceConstants.PREF_BSL_LS_UPDATE_CHANNEL,
                    PreferenceConstants.DEFAULT_BSL_LS_UPDATE_CHANNEL, null));
            Path executable =
                BslServerInstaller.ensureServer(stateFolder, TimeoutDownloads::open, channel, monitor);
            sources = Files.createTempDirectory(SOURCES_PREFIX);
            reports = Files.createTempDirectory(REPORT_PREFIX);
            Path report = new ProcessAnalyzeRunner().analyze(executable, sources, reports, null, monitor);
            List<DiagnosticsCatalog.Entry> entries =
                DiagnosticsCatalog.fromReport(SarifParser.parse(report, PROJECT_KEY));
            DiagnosticsCatalog.save(stateFolder.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME), entries);
            return entries;
        }
        finally
        {
            deleteQuietly(sources);
            deleteQuietly(reports);
        }
    }

    private static void deleteQuietly(Path folder)
    {
        if (folder == null)
        {
            return;
        }
        try (Stream<Path> files = Files.walk(folder))
        {
            files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
        catch (IOException e)
        {
            // The system cleans its temporary folder up as well.
        }
    }
}
