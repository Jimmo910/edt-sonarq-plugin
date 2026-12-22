/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.analysis.TimeoutDownloads;
import ru.jimmo.edt.sonarq.core.live.LiveConfiguration;
import ru.jimmo.edt.sonarq.core.live.LiveEngine;
import ru.jimmo.edt.sonarq.core.live.LiveEngineSettings;
import ru.jimmo.edt.sonarq.core.live.MirrorWorkspace;
import ru.jimmo.edt.sonarq.core.localanalysis.BslServerInstaller;
import ru.jimmo.edt.sonarq.core.localanalysis.SafeFileNames;

/** The BSL Language Server the plug-in downloads, or the one of the settings, with mirrors in the plug-in's folder. */
final class InstalledEngine implements EngineHost
{
    private final Path stateFolder;

    /** The mirrors by source folder; one object each, because only its own calls wait for each other. */
    private final Map<Path, MirrorWorkspace> mirrors = new HashMap<>();

    /**
     * @param stateFolder the folder for the state of the plug-in, not {@code null}
     */
    InstalledEngine(Path stateFolder)
    {
        this.stateFolder = stateFolder;
    }

    @Override
    public boolean isInstalled(SessionSettings settings)
    {
        return settings.executable() != null || BslServerInstaller.isInstalled(stateFolder);
    }

    @Override
    public Path install(SessionSettings settings, IProgressMonitor monitor) throws IOException
    {
        if (settings.executable() == null)
        {
            return BslServerInstaller.ensureServer(stateFolder, TimeoutDownloads::open, settings.channel(), monitor);
        }
        if (!Files.isRegularFile(settings.executable()))
        {
            throw new IOException("No such file: " + settings.executable()); //$NON-NLS-1$
        }
        return settings.executable();
    }

    @Override
    public Mirror refreshMirror(String project, Path source, BooleanSupplier cancelled) throws IOException
    {
        MirrorWorkspace mirror = mirror(project, source);
        try
        {
            return new Mirror(mirror.root(), mirror.refresh(cancelled));
        }
        catch (IOException e)
        {
            // The folder may have been removed; the next attempt makes a new one.
            forget(source);
            throw e;
        }
    }

    private synchronized void forget(Path source)
    {
        mirrors.remove(source);
    }

    private synchronized MirrorWorkspace mirror(String project, Path source) throws IOException
    {
        MirrorWorkspace mirror = mirrors.get(source);
        if (mirror == null)
        {
            String name = SafeFileNames.segmentFor(project + '|' + source);
            mirror = new MirrorWorkspace(source, folder("mirrors").resolve(name)); //$NON-NLS-1$
            mirrors.put(source, mirror);
        }
        return mirror;
    }

    @Override
    public LiveAnalyzer create(Path executable, Path mirrorRoot, LiveConfiguration configuration) throws IOException
    {
        return LiveAnalyzer.of(new LiveEngine(LiveEngineSettings.of(executable, mirrorRoot, configuration,
            configuration.write(folder("configurations"))))); //$NON-NLS-1$
    }

    private Path folder(String name)
    {
        return stateFolder.resolve("live").resolve(name); //$NON-NLS-1$
    }
}
