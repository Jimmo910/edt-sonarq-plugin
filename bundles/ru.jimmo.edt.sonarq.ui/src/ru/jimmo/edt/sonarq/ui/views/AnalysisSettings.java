/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.core.resources.IProject;

import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.session.ServerProject;
import ru.jimmo.edt.sonarq.ui.session.SessionManager;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;
import ru.jimmo.edt.sonarq.ui.settings.ServerlessWork;
import ru.jimmo.edt.sonarq.ui.settings.SonarConnectionFactory;

/**
 * Tells whether the SonarQube project somebody wants to analyse is still the one of the settings. A session hears of
 * changed settings a little later, so what it says is compared with what is stored: otherwise the code could be sent to
 * a project of another server that happens to have the same key.
 *
 * <p>May be used in any thread.
 */
final class AnalysisSettings
{
    private final Supplier<Optional<SonarConnection>> connections;

    private final Function<String, ProjectBinding> stored;

    private final Supplier<ServerProject> current;

    /**
     * @param connections gives the present connection, not {@code null}
     * @param stored gives the stored binding for the address of a server, not configured when there is none, not
     *     {@code null}
     * @param current gives the project the session works with now, {@code null} for none; not {@code null}
     */
    AnalysisSettings(Supplier<Optional<SonarConnection>> connections, Function<String, ProjectBinding> stored,
        Supplier<ServerProject> current)
    {
        this.connections = connections;
        this.stored = stored;
        this.current = current;
    }

    /**
     * @param project the workspace project, not {@code null}
     * @return its settings, never {@code null}
     */
    static AnalysisSettings of(IProject project)
    {
        return new AnalysisSettings(new SonarConnectionFactory()::create,
            serverUrl -> new ProjectBindingStore().load(project, serverUrl),
            () -> new ServerlessWork().isFor(project.getName()) ? null : SessionManager.getInstance()
                .flatMap(manager -> manager.find(project)).map(session -> session.state().serverProject())
                .orElse(null));
    }

    /**
     * @param wanted the project to analyse, not {@code null}
     * @return the connection with its server, empty when the settings say something else by now
     */
    Optional<SonarConnection> connectionTo(ServerProject wanted)
    {
        Optional<SonarConnection> connection =
            connections.get().filter(present -> present.baseUrl().equals(wanted.serverUrl()));
        // A binding whose prefix could not be verified is not stored; then only the session knows it.
        ProjectBinding binding = stored.apply(wanted.serverUrl());
        boolean same = !binding.isConfigured() || binding.equals(wanted.binding());
        return same && wanted.equals(current.get()) ? connection : Optional.empty();
    }

    /**
     * @param wanted the project to analyse, not {@code null}
     * @param used the connection the analysis was prepared with, not {@code null}
     * @return whether the settings still say the same
     */
    boolean isUnchanged(ServerProject wanted, SonarConnection used)
    {
        return connectionTo(wanted).filter(used::equals).isPresent();
    }
}
