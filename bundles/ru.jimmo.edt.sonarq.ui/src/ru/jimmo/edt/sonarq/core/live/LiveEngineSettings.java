/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.nio.file.Path;
import java.util.List;

/**
 * What a {@link LiveEngine} runs. A change of any part needs a new engine.
 *
 * @param command the command that starts the server, without the arguments of its LSP mode; normally only the
 *     launcher
 * @param mirrorRoot the folder with the mirrored files, see {@link MirrorWorkspace#root()}
 * @param configuration the rules to evaluate
 * @param configurationFile the file {@link LiveConfiguration#write(Path)} has made of {@code configuration}
 * @param maxHeapMb the heap limit of the server, in megabytes
 * @param timings the time limits
 */
public record LiveEngineSettings(List<String> command, Path mirrorRoot, LiveConfiguration configuration,
    Path configurationFile, int maxHeapMb, LiveTimings timings)
{
    /** The default heap limit: enough for a configuration of 15 000 modules when their files are empty. */
    public static final int DEFAULT_MAX_HEAP_MB = 1024;

    /** Copies the command. */
    public LiveEngineSettings
    {
        command = List.copyOf(command);
    }

    /**
     * Creates settings with the default heap and time limits.
     *
     * @param executable the launcher of the server, not {@code null}
     * @param mirrorRoot the folder with the mirrored files, not {@code null}
     * @param configuration the rules to evaluate, not {@code null}
     * @param configurationFile the written configuration, not {@code null}
     * @return the settings, never {@code null}
     */
    public static LiveEngineSettings of(Path executable, Path mirrorRoot, LiveConfiguration configuration,
        Path configurationFile)
    {
        return new LiveEngineSettings(List.of(executable.toString()), mirrorRoot, configuration, configurationFile,
            DEFAULT_MAX_HEAP_MB, LiveTimings.DEFAULT);
    }
}
