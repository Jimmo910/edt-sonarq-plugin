/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.IProgressMonitor;
import org.osgi.service.prefs.BackingStoreException;

import ru.jimmo.edt.sonarq.core.binding.BindingConfidence;
import ru.jimmo.edt.sonarq.core.binding.BindingFinder;
import ru.jimmo.edt.sonarq.core.binding.BindingProposal;
import ru.jimmo.edt.sonarq.core.client.IBindingClient;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClients;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/** Returns the stored binding of an EDT project or finds one on the server. */
public final class ProjectBindingResolver
{
    private final ProjectBindingStore store = new ProjectBindingStore();

    private final IBindingClient client;

    private final String serverUrl;

    /**
     * Creates a resolver for a server.
     *
     * @param connection the server connection, not {@code null}
     */
    public ProjectBindingResolver(SonarConnection connection)
    {
        this(SonarHttpClients.shared(connection), connection.baseUrl());
    }

    /**
     * Creates a resolver with a given client.
     *
     * @param client the server client, not {@code null}
     * @param serverUrl the URL of its server, not {@code null}
     */
    ProjectBindingResolver(IBindingClient client, String serverUrl)
    {
        this.client = client;
        this.serverUrl = serverUrl;
    }

    /**
     * Returns the stored binding or searches for one. A sure result is remembered in the workspace; nothing
     * is written to the project. A project suggested by its name alone is only returned in the proposal, for
     * the user to confirm. Reads git and calls the server, so it must not run in the UI thread.
     *
     * @param project the open EDT project, not {@code null}
     * @param monitor the monitor that cancels the search, not {@code null}
     * @return the binding and its origin, never {@code null}
     * @throws SonarServerException if the server cannot be searched
     * @throws org.eclipse.core.runtime.OperationCanceledException if the monitor is cancelled
     */
    public BindingResolution resolve(IProject project, IProgressMonitor monitor) throws SonarServerException
    {
        Optional<BindingResolution> stored = stored(project);
        if (stored.isPresent())
        {
            return stored.get();
        }
        BindingProposal proposal = propose(project, monitor);
        // The user may have set a binding during the search.
        ProjectBinding explicit = store.loadExplicit(project);
        if (explicit.isConfigured())
        {
            return new BindingResolution(BindingResolution.Source.PROJECT, explicit, null);
        }
        if (!proposal.isUsable())
        {
            return new BindingResolution(BindingResolution.Source.UNRESOLVED, explicit, proposal);
        }
        String prefix = proposal.prefixCheck().prefix();
        // A prefix that could not be verified yet is used, but searched for again next time.
        if (proposal.prefixCheck().passed())
        {
            remember(project, proposal.projectKey(), prefix);
        }
        return new BindingResolution(BindingResolution.Source.FOUND,
            explicit.withProject(proposal.projectKey(), prefix), proposal);
    }

    private Optional<BindingResolution> stored(IProject project)
    {
        ProjectBinding explicit = store.loadExplicit(project);
        if (explicit.isConfigured())
        {
            return Optional.of(new BindingResolution(BindingResolution.Source.PROJECT, explicit, null));
        }
        return store.loadAutomatic(project, serverUrl)
            .map(binding -> new BindingResolution(BindingResolution.Source.WORKSPACE, binding, null));
    }

    private BindingProposal propose(IProject project, IProgressMonitor monitor) throws SonarServerException
    {
        IPath location = project.getLocation();
        if (location == null)
        {
            return BindingProposal.undecided(BindingConfidence.NONE, List.of(), List.of());
        }
        Path folder = Path.of(location.toOSString());
        return RequestCancellation.callWith(monitor,
            () -> new BindingFinder(client).find(folder, project.getName()));
    }

    private void remember(IProject project, String projectKey, String prefix)
    {
        try
        {
            store.saveAutomatic(project, serverUrl, projectKey, prefix);
        }
        catch (BackingStoreException e)
        {
            // The binding is still good for now; it will be searched for again.
            SonarqPlugin.getInstance().getLog().error(e.getMessage(), e);
        }
    }
}
