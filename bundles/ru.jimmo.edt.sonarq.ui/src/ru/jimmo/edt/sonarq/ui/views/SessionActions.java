/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.preference.PreferenceDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.dialogs.PreferencesUtil;
import org.osgi.service.prefs.BackingStoreException;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.editors.EditorIssue;
import ru.jimmo.edt.sonarq.ui.editors.IssueActions;
import ru.jimmo.edt.sonarq.ui.issues.IssuesActions;
import ru.jimmo.edt.sonarq.ui.issues.IssuesActions.Failure;
import ru.jimmo.edt.sonarq.ui.issues.IssuesMessages;
import ru.jimmo.edt.sonarq.ui.preferences.ServerProjectQuestion;
import ru.jimmo.edt.sonarq.ui.preferences.SettingsField;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus;
import ru.jimmo.edt.sonarq.ui.session.ProjectSession;
import ru.jimmo.edt.sonarq.ui.session.ServerProject;
import ru.jimmo.edt.sonarq.ui.session.SessionState;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;
import ru.jimmo.edt.sonarq.ui.settings.ServerlessWork;
import ru.jimmo.edt.sonarq.ui.settings.SonarConnectionFactory;

/** Does what the user asks for in the issues view, for the project it shows. Must be used in the UI thread. */
final class SessionActions implements IssuesActions
{
    private static final String SETTINGS_PAGE = "ru.jimmo.edt.sonarq.ui.preferences.main"; //$NON-NLS-1$

    private static final String PROJECT_PAGE = "ru.jimmo.edt.sonarq.ui.properties.project"; //$NON-NLS-1$

    /** How long to wait for the line of an issue after its module was opened, in milliseconds. */
    private static final int LINE_WAIT = 15_000;

    private final IssuesView view;

    /** What waits for the line of its issue, or {@code null}. */
    private Waiting waiting;

    /**
     * @param view the view, not {@code null}
     */
    SessionActions(IssuesView view)
    {
        this.view = view;
    }

    private void withSession(Consumer<ProjectSession> action)
    {
        ProjectSession session = view.session();
        if (session != null)
        {
            action.accept(session);
        }
    }

    /** Does something with what the user sees; the session may have gone on since. */
    private void withShown(BiConsumer<ProjectSession, SessionState> action)
    {
        withSession(session ->
        {
            if (view.shown() != null)
            {
                action.accept(session, view.shown());
            }
        });
    }

    @Override
    public void refresh()
    {
        withSession(ProjectSession::refresh);
    }

    @Override
    public void cancel()
    {
        withSession(ProjectSession::cancelRefresh);
    }

    @Override
    public void openSettings()
    {
        ProjectSession session = view.session();
        boolean engineFile =
            session != null && session.state().engine().problem() == EngineStatus.Problem.ENGINE_FILE;
        openSettings(engineFile ? SettingsField.ENGINE : null);
    }

    private boolean openSettings(SettingsField field)
    {
        PreferenceDialog dialog = PreferencesUtil.createPreferenceDialogOn(shell(), SETTINGS_PAGE, null, field);
        return dialog != null && dialog.open() == Window.OK;
    }

    /** After the dialog a project that was used without a server goes back to it, if there is one now. */
    @Override
    public void connect()
    {
        ProjectSession session = view.session();
        boolean denied = session != null && deniedToken(session.state());
        if (openSettings(denied ? SettingsField.TOKEN : SettingsField.ADDRESS) && session != null
            && session.state().binding().kind() == BindingState.Kind.WITHOUT_SERVER
            && !new ServerlessWork().isForAll() && new SonarConnectionFactory().baseUrl().isPresent())
        {
            session.workWithoutServer(false);
        }
    }

    private static boolean deniedToken(SessionState state)
    {
        return Stream.of(state.list().failure(), state.scope().failure(), state.binding().failure())
            .anyMatch(failure -> failure == FailureKind.UNAUTHORIZED || failure == FailureKind.INVALID_TOKEN);
    }

    @Override
    public void workWithoutServer()
    {
        withSession(session -> session.workWithoutServer(true));
    }

    @Override
    public void enableLive()
    {
        IEclipsePreferences node = InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);
        node.putBoolean(PreferenceConstants.PREF_LIVE_ANALYSIS, true);
        try
        {
            node.flush();
        }
        catch (BackingStoreException e)
        {
            // The setting is still good until the next start.
            log(e);
        }
    }

    @Override
    public void checkProject()
    {
        withSession(ProjectSession::checkWholeProject);
    }

    @Override
    public void hideNotice()
    {
        view.showNotice(null);
    }

    @Override
    public void chooseProject(String projectId)
    {
        view.chooseProject(projectId);
    }

    @Override
    public void chooseScope(String scopeId)
    {
        withShown((session, shown) ->
        {
            if (shown.serverProject() != null)
            {
                session.chooseScope(shown.serverProject(), SessionViewMapper.choice(scopeId));
            }
        });
    }

    @Override
    public void confirmProposedProject()
    {
        withShown(ProjectSession::confirmBinding);
    }

    /** A project named in the settings of the workspace project can only be changed there. */
    @Override
    public void chooseServerProject()
    {
        IProject project = view.project();
        ProjectSession session = view.session();
        SessionState shown = view.shown();
        if (project == null || session == null || shown == null || shown.serverUrl() == null)
        {
            return;
        }
        if (new ProjectBindingStore().loadExplicit(project).isConfigured())
        {
            openProjectSettings();
            return;
        }
        new ServerProjectQuestion(shell(), project).ask(shown.serverUrl(), shown.binding().proposal())
            .ifPresent(key -> session.chooseBinding(shown.serverUrl(), key));
    }

    void openProjectSettings()
    {
        PreferenceDialog dialog =
            PreferencesUtil.createPropertyDialogOn(shell(), view.project(), PROJECT_PAGE, null, null);
        if (dialog != null)
        {
            dialog.open();
        }
    }

    @Override
    public void openIssue(MergedIssue issue)
    {
        if (open(issue) && issue.place() == IssuePlace.REPORTED)
        {
            // The open module is compared with the analysed text, and then the present line is known.
            await(new Waiting(issue, false));
        }
    }

    private boolean open(MergedIssue issue)
    {
        IFile file = view.project().getFile(IPath.fromPortableString(issue.path()));
        if (IssueNavigation.open(view.getSite().getPage(), file, issue))
        {
            return true;
        }
        MessageDialog.openInformation(shell(), IssuesMessages.Action_OpenFile,
            NLS.bind(Messages.IssuesView_FileUnavailable, issue.path()));
        return false;
    }

    /**
     * Only a line compared with the present text may be wrapped in comments. For a module that is not open the server
     * tells only the analysed line, so the module is opened and the comments follow when the line is known.
     */
    @Override
    public void suppress(MergedIssue issue)
    {
        if (issue.place() == IssuePlace.REPORTED)
        {
            if (open(issue))
            {
                await(new Waiting(issue, true));
            }
            return;
        }
        IssueActions.suppress(EditorIssue.of(view.project().getFile(IPath.fromPortableString(issue.path())), issue));
    }

    private void await(Waiting next)
    {
        waiting = next;
        shell().getDisplay().timerExec(LINE_WAIT, () ->
        {
            if (waiting == next)
            {
                waiting = null;
                if (next.suppress() && view.session() != null)
                {
                    refuse();
                }
            }
        });
        withSession(session -> issuesChanged(session.issues()));
    }

    private void refuse()
    {
        MessageDialog.openInformation(shell(), Messages.Suppress_Refused_Title, Messages.View_LineUnknown);
    }

    /**
     * Continues with the issue whose line was not known.
     *
     * @param issues the issues shown now, not {@code null}
     */
    void issuesChanged(ProjectIssuesSnapshot issues)
    {
        if (waiting == null)
        {
            return;
        }
        FileIssues file = issues.files().get(waiting.issue().path());
        MergedIssue now = file == null ? null : file.issues().stream()
            .filter(issue -> issue.id().equals(waiting.issue().id())).findFirst().orElse(null);
        if (now != null && now.place() == IssuePlace.REPORTED)
        {
            return;
        }
        Waiting ended = waiting;
        waiting = null;
        if (now == null)
        {
            // Fixed or suppressed already.
            return;
        }
        if (ended.suppress())
        {
            if (now.place() == IssuePlace.LINE)
            {
                suppress(now);
            }
            else
            {
                refuse();
            }
        }
        else if (now.place() == IssuePlace.LINE && now.issue().line() != ended.issue().issue().line())
        {
            open(now);
        }
    }

    /** Forgets the issue that waits, because the view shows another project. */
    void projectChanged()
    {
        waiting = null;
    }

    @Override
    public void openRule(String ruleKey)
    {
        Optional<ServerProject> bound = Optional.ofNullable(view.shown()).map(SessionState::serverProject);
        IssueActions.openRule(bound.map(ServerProject::serverUrl), ruleKey);
    }

    /**
     * Opens the page of an issue on the server.
     *
     * @param issue the issue, not {@code null}
     */
    void openOnServer(MergedIssue issue)
    {
        withShown((session, shown) -> IssueLinks.page(shown, issue).ifPresent(IssueActions::openPage));
    }

    @Override
    public void retry(Failure failure)
    {
        withSession(failure == Failure.LIVE ? ProjectSession::retryLive : ProjectSession::refresh);
    }

    @Override
    public void showDetails(Failure failure)
    {
        withShown((session, shown) ->
        {
            boolean live = failure == Failure.LIVE;
            new DetailsDialog(shell(), live ? Messages.Details_LiveTitle : Messages.Details_ServerTitle,
                live ? FailureDetails.live(shown) : FailureDetails.server(shown)).open();
        });
    }

    private Shell shell()
    {
        return view.getSite().getShell();
    }

    private static void log(Exception e)
    {
        Platform.getLog(SessionActions.class).error(e.getMessage(), e);
    }

    /**
     * An issue whose module was opened to find out its line.
     *
     * @param issue the issue as it was
     * @param suppress whether to suppress it then, or only to show it
     */
    private record Waiting(MergedIssue issue, boolean suppress)
    {
    }
}
