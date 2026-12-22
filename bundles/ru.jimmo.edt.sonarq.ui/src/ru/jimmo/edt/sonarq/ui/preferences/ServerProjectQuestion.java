/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.Optional;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.dialogs.IInputValidator;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.ProgressMonitorDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Shell;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.binding.BindingFinder;
import ru.jimmo.edt.sonarq.core.binding.BindingProposal;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClients;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;
import ru.jimmo.edt.sonarq.ui.settings.SonarConnectionFactory;

/** Asks the user which SonarQube project belongs to a workspace project. Must be used in the UI thread. */
public final class ServerProjectQuestion
{
    private final Shell shell;

    private final IProject project;

    /**
     * @param shell the parent of the dialogs, not {@code null}
     * @param project the workspace project with a location, not {@code null}
     */
    public ServerProjectQuestion(Shell shell, IProject project)
    {
        this.shell = shell;
        this.project = project;
    }

    /**
     * Lets the user choose among the found projects, or enter a key when nothing similar was found.
     *
     * @param serverUrl the server to choose from, not {@code null}
     * @param known what a search has found already, or {@code null} to search now, which can be cancelled
     * @return the key of the project, empty when the user chose none, never {@code null}
     */
    public Optional<String> ask(String serverUrl, BindingProposal known)
    {
        BindingProposal proposal = known != null && !known.candidates().isEmpty() ? known : search(serverUrl);
        if (proposal == null)
        {
            return Optional.empty();
        }
        if (proposal.candidates().isEmpty())
        {
            return askKey();
        }
        BindingCandidate chosen =
            new SonarProjectChooser(shell, Messages.PropertyPage_ChooseMessage, proposal.candidates()).choose();
        return Optional.ofNullable(chosen).map(BindingCandidate::key);
    }

    private Optional<String> askKey()
    {
        IInputValidator notBlank = text -> text.isBlank() ? "" : null; //$NON-NLS-1$
        InputDialog dialog =
            new InputDialog(shell, Messages.PropertyPage_ChooseTitle, Messages.Choice_Key, null, notBlank);
        return dialog.open() == Window.OK ? Optional.of(dialog.getValue().trim()) : Optional.empty();
    }

    /** Returns {@code null} when the search was cancelled or failed; the user knows about it then. */
    private BindingProposal search(String serverUrl)
    {
        BindingProposal[] found = new BindingProposal[1];
        try
        {
            new ProgressMonitorDialog(shell).run(true, true, monitor ->
            {
                monitor.beginTask(Messages.Choice_Progress, IProgressMonitor.UNKNOWN);
                try
                {
                    found[0] = search(serverUrl, monitor);
                }
                catch (SonarServerException e)
                {
                    throw new InvocationTargetException(e);
                }
                catch (OperationCanceledException e)
                {
                    throw new InterruptedException();
                }
            });
            return found[0];
        }
        catch (InvocationTargetException e)
        {
            Platform.getLog(ServerProjectQuestion.class).warn("The search for the project failed", e); //$NON-NLS-1$
            String reason = e.getCause() instanceof SonarServerException failure
                ? ServerFailureMessages.headline(failure) : Messages.PreferencePage_TestUnexpected;
            MessageDialog.openError(shell, Messages.PropertyPage_ChooseTitle,
                NLS.bind(Messages.Choice_Failed, reason));
        }
        catch (InterruptedException e)
        {
            // Cancelled by the user.
        }
        return null;
    }

    private BindingProposal search(String serverUrl, IProgressMonitor monitor) throws SonarServerException
    {
        SonarConnection connection = new SonarConnectionFactory().create()
            .filter(found -> found.baseUrl().equals(serverUrl)).orElseThrow(
                () -> new SonarServerException(FailureKind.INVALID_URL, "No such server address", null)); //$NON-NLS-1$
        Path folder = Path.of(project.getLocation().toOSString());
        return RequestCancellation.callWith(monitor,
            () -> new BindingFinder(SonarHttpClients.shared(connection)).find(folder, project.getName()));
    }
}
