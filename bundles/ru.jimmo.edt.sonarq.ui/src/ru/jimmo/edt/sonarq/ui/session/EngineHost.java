/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.live.LiveConfiguration;
import ru.jimmo.edt.sonarq.core.live.MirrorChanges;

/** Provides everything a live engine is made of. All methods may be slow and are called in the background. */
public interface EngineHost
{
    /**
     * @param settings the settings, not {@code null}
     * @return whether the engine is there, so that {@link #install} has nothing big to download
     */
    boolean isInstalled(SessionSettings settings);

    /**
     * Installs or updates the engine.
     *
     * @param settings the settings, not {@code null}
     * @param monitor cancels the work and, if it is a
     *     {@link ru.jimmo.edt.sonarq.core.localanalysis.DownloadProgress}, follows it. Not {@code null}
     * @return the launcher, never {@code null}
     * @throws IOException when there is no engine and it cannot be downloaded
     */
    Path install(SessionSettings settings, IProgressMonitor monitor) throws IOException;

    /**
     * Brings the mirror of a project up to date. Calls for one project never overlap.
     *
     * @param project the name of the workspace project, not {@code null}
     * @param source the folder with its sources, not {@code null}
     * @param cancelled tells when to stop, not {@code null}
     * @return the mirror, never {@code null}
     * @throws IOException when it cannot be written
     */
    Mirror refreshMirror(String project, Path source, BooleanSupplier cancelled) throws IOException;

    /**
     * Makes an engine without starting it.
     *
     * @param executable the launcher, not {@code null}
     * @param mirrorRoot the folder with the mirrored files, not {@code null}
     * @param configuration the rules, not {@code null}
     * @return the stopped engine, never {@code null}
     * @throws IOException when the configuration cannot be written
     */
    LiveAnalyzer create(Path executable, Path mirrorRoot, LiveConfiguration configuration) throws IOException;

    /**
     * A mirror that is up to date.
     *
     * @param root the folder with its files
     * @param changes what the refresh changed
     */
    record Mirror(Path root, MirrorChanges changes)
    {
    }
}
