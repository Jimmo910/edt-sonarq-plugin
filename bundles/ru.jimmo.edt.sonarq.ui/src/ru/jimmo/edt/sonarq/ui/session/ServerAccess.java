/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Optional;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.serverdata.ServerDataCache;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.settings.BindingResolution;

/** The server as one project uses it. All methods may be slow and are called in the background. */
public interface ServerAccess
{
    /**
     * Reads the address and the token.
     *
     * @return the connection, empty when the address is not set
     */
    Optional<SonarConnection> connection();

    /**
     * Tells when the server has to be asked again because of the settings. The token itself is not read, because that
     * may ask the user for a password.
     *
     * @return a value that differs from the one before when the token, the certificate file or the timeout was changed,
     *     never {@code null}
     */
    Object revision();

    /**
     * @param connection the connection, not {@code null}
     * @return the client, never {@code null}
     */
    IServerDataClient client(SonarConnection connection);

    /**
     * @param serverUrl the address of the server, not {@code null}
     * @return the only cache of this server, never {@code null}
     */
    ServerDataCache cache(String serverUrl);

    /**
     * Searches the server for the project. A sure result is remembered.
     *
     * @param connection the connection, not {@code null}
     * @param monitor cancels the search, not {@code null}
     * @return the binding or a proposal, never {@code null}
     * @throws SonarServerException when the server cannot be searched
     */
    BindingResolution findBinding(SonarConnection connection, IProgressMonitor monitor) throws SonarServerException;

    /**
     * Remembers the project the user chose.
     *
     * @param connection the connection, not {@code null}
     * @param projectKey the key of the SonarQube project, not {@code null}
     * @param pathPrefix the folder of the workspace project in the repository, or {@code null} to find it out
     * @param monitor cancels the work, not {@code null}
     * @return the binding, never {@code null}
     * @throws SonarServerException when the prefix cannot be found out
     */
    ProjectBinding bind(SonarConnection connection, String projectKey, String pathPrefix, IProgressMonitor monitor)
        throws SonarServerException;
}
