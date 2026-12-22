/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.jobs.IJobChangeEvent;
import org.eclipse.core.runtime.jobs.JobChangeAdapter;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.widgets.Display;

import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchConfig;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClients;
import ru.jimmo.edt.sonarq.core.provider.AnalysisTarget;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.session.ServerProject;
import ru.jimmo.edt.sonarq.ui.settings.AnalysisLaunchConfigFactory;
import ru.jimmo.edt.sonarq.ui.settings.SecureTokenStore;

/**
 * Starts the analysis of the checked-out branch on the server for the issues view, one at a time. {@link AnalysisJob}
 * decides whether it may run and asks before anything on the server is overwritten. Must be used in the UI thread.
 */
final class AnalysisLauncher
{
    private final Display display;

    private final Consumer<String> status;

    private final Consumer<IProject> success;

    /** The running analysis, or {@code null}. */
    private AnalysisJob running;

    private boolean disposed;

    /**
     * @param display the display of the workbench, not {@code null}
     * @param status gets what is going on, in the UI thread, not {@code null}
     * @param success gets the project whose analysis the server has processed, in the UI thread, not {@code null}
     */
    AnalysisLauncher(Display display, Consumer<String> status, Consumer<IProject> success)
    {
        this.display = display;
        this.status = status;
        this.success = success;
    }

    /**
     * Starts an analysis, unless the settings say something else than what the user sees.
     *
     * @param project the project with a location, not {@code null}
     * @param wanted the SonarQube project the view shows for it, not {@code null}
     */
    void launch(IProject project, ServerProject wanted)
    {
        if (running != null)
        {
            status.accept(Messages.Analysis_AlreadyRunning);
            return;
        }
        AnalysisSettings settings = AnalysisSettings.of(project);
        Optional<SonarConnection> connection = settings.connectionTo(wanted);
        if (connection.isEmpty())
        {
            status.accept(Messages.Analysis_SettingsChanged);
            return;
        }
        AnalysisLaunchConfig config = new AnalysisLaunchConfigFactory().create();
        AnalysisRequest request = new AnalysisRequest(project, wanted.binding(), connection.get(), config,
            new SecureTokenStore().loadCiSecret(config.ciUrl()),
            Path.of(SonarqPlugin.getInstance().getStateLocation().toOSString()),
            SonarHttpClients.shared(connection.get()));
        AnalysisJob job = new AnalysisJob(request, () -> settings.isUnchanged(wanted, connection.get()),
            (target, cancelled) -> UiQuestion.ask(this::post, () -> confirm(target, wanted.binding().projectKey()),
                cancelled),
            () -> post(() -> tell(() -> success.accept(project))),
            text -> post(() -> tell(() -> status.accept(text))));
        job.addJobChangeListener(new JobChangeAdapter()
        {
            @Override
            public void done(IJobChangeEvent event)
            {
                post(() -> finished(job, event.getResult()));
            }
        });
        running = job;
        job.schedule();
    }

    /** Cancels the running analysis: without the view nobody would see its result. */
    void dispose()
    {
        disposed = true;
        if (running != null)
        {
            running.cancel();
        }
    }

    private boolean post(Runnable task)
    {
        try
        {
            display.asyncExec(task);
            return true;
        }
        catch (SWTException e)
        {
            // The workbench is closing.
            return false;
        }
    }

    private void tell(Runnable message)
    {
        if (!disposed)
        {
            message.run();
        }
    }

    private boolean confirm(AnalysisTarget target, String projectKey)
    {
        if (disposed)
        {
            return false;
        }
        // Without a parent JFace takes the topmost modal shell, which may be the progress dialog of the job. Cancel is
        // the default button, because the question appears while the user may be typing.
        MessageDialog dialog = new MessageDialog(null, AnalysisTargetMessages.title(target), null,
            AnalysisTargetMessages.question(target, projectKey), MessageDialog.WARNING, 1,
            IDialogConstants.OK_LABEL, IDialogConstants.CANCEL_LABEL);
        return dialog.open() == Window.OK;
    }

    private void finished(AnalysisJob job, IStatus result)
    {
        running = null;
        if (result.getSeverity() == IStatus.CANCEL)
        {
            tell(() -> status.accept(job.uploaded() ? Messages.Analysis_WaitCancelled : Messages.Analysis_Cancelled));
        }
        else if (result.getSeverity() == IStatus.ERROR)
        {
            tell(() -> status.accept(NLS.bind(Messages.IssuesView_Status_Error, result.getMessage())));
        }
    }
}
