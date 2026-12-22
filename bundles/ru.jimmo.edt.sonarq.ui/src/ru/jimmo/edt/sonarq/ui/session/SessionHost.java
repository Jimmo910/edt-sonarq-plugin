/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Path;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;

/** What a session needs of its workspace project. All methods may be slow and are called in the background. */
public interface SessionHost
{
    /**
     * @return the name of the workspace project, never {@code null}
     */
    String name();

    /**
     * @return the folder of the project, never {@code null}
     */
    Path folder();

    /**
     * @return the current settings, never {@code null}
     */
    SessionSettings settings();

    /**
     * @return the binding set by the user or found earlier for the configured server,
     *     {@linkplain ProjectBinding#isConfigured() not configured} when there is none; never {@code null}
     */
    ProjectBinding storedBinding();

    /**
     * Remembers for this project that the user works without a server, or that he does not any more.
     *
     * @param withoutServer whether he does
     */
    void storeWithoutServer(boolean withoutServer);

    /**
     * Reads the saved text of a file.
     *
     * @param path the project-relative path, not {@code null}
     * @return the text, empty when it cannot be read
     */
    Optional<String> read(String path);

    /**
     * @return the server of the settings, never {@code null}
     */
    ServerAccess server();
}
