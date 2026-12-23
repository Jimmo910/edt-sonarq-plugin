/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.client.SonarServerException;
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
     * @param serverUrl the address of the server, or {@code null} for none. It is given, because the one in the
     *     settings may change while they are read
     * @return the binding set by the user or found earlier on this server,
     *     {@linkplain ProjectBinding#isConfigured() not configured} when there is none; never {@code null}
     */
    ProjectBinding storedBinding(String serverUrl);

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
     * Checks the whole project on this computer. Takes minutes for a large configuration.
     *
     * @param starting called after the preparations, which may take minutes too, right before the files of the project
     *     are read; not {@code null}
     * @param monitor cancels the check, not {@code null}
     * @return the found issues; their components are named by {@link #name()} and the project-relative path. Never
     *     {@code null}
     * @throws SonarServerException when the check fails, with a text for the user
     */
    ProjectCheck checkWholeProject(Runnable starting, IProgressMonitor monitor) throws SonarServerException;

    /**
     * @return what the result of a check of the whole project depends on now, besides the modules, never {@code null}
     * @throws IOException if the configuration in the project cannot be read
     */
    CheckConditions checkConditions() throws IOException;

    /**
     * @return keeps the results of these checks, never {@code null}
     */
    CheckStore checks();

    /**
     * @return the server of the settings, never {@code null}
     */
    ServerAccess server();
}
