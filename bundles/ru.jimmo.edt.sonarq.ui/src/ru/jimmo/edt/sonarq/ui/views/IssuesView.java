/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.IResourceChangeListener;
import org.eclipse.core.resources.IResourceDelta;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.Adapters;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IActionBars;
import org.eclipse.ui.IPartListener2;
import org.eclipse.ui.ISelectionListener;
import org.eclipse.ui.ISelectionService;
import org.eclipse.ui.IWorkbenchPartReference;
import org.eclipse.ui.actions.ActionFactory;
import org.eclipse.ui.part.ViewPart;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.SonarqStartup;
import ru.jimmo.edt.sonarq.ui.editors.EditorDocument;
import ru.jimmo.edt.sonarq.ui.editors.IssueRevealTarget;
import ru.jimmo.edt.sonarq.ui.editors.OpenEditors;
import ru.jimmo.edt.sonarq.ui.issues.BannerModel;
import ru.jimmo.edt.sonarq.ui.issues.IssueKey;
import ru.jimmo.edt.sonarq.ui.issues.IssuesMessages;
import ru.jimmo.edt.sonarq.ui.issues.IssuesPresenter;
import ru.jimmo.edt.sonarq.ui.issues.ProjectOption;
import ru.jimmo.edt.sonarq.ui.issues.UserCommand;
import ru.jimmo.edt.sonarq.ui.issues.ViewAction;
import ru.jimmo.edt.sonarq.ui.issues.ViewInput;
import ru.jimmo.edt.sonarq.ui.issues.swt.IssuesPanel;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus;
import ru.jimmo.edt.sonarq.ui.session.ProjectSession;
import ru.jimmo.edt.sonarq.ui.session.ServerProject;
import ru.jimmo.edt.sonarq.ui.session.SessionContents;
import ru.jimmo.edt.sonarq.ui.session.SessionListener;
import ru.jimmo.edt.sonarq.ui.session.SessionManager;
import ru.jimmo.edt.sonarq.ui.session.SessionState;

/**
 * The issues of one project. The project is that of the active module or of the selection in the navigator, see
 * {@link ProjectFollower}; its session loads and refreshes the issues, and the view only shows them.
 *
 * <p>A hidden view does nothing: it neither starts sessions nor draws.
 */
public final class IssuesView extends ViewPart implements IssueRevealTarget
{
    /** The view id. */
    public static final String VIEW_ID = "ru.jimmo.edt.sonarq.ui.views.issues"; //$NON-NLS-1$

    /** The navigators whose selection the view follows: that of EDT and that of Eclipse. */
    private static final List<String> NAVIGATORS = List.of("com._1c.g5.v8.dt.ui2.navigator", //$NON-NLS-1$
        "org.eclipse.ui.navigator.ProjectExplorer"); //$NON-NLS-1$

    /** How long an issue to be shown is waited for while its list is being loaded, in milliseconds. */
    private static final int REVEAL_WAIT = 60_000;

    private final ProjectFollower<IProject> follower = new ProjectFollower<>();

    private final AtomicBoolean updating = new AtomicBoolean();

    private final SessionListener sessionListener = (state, issues) -> updateLater();

    private final ISelectionListener selectionListener = (part, selection) -> selected(selection);

    private final OpenEditors.Listener editorListener = new EditorListener();

    private final IPartListener2 partListener = new VisibilityListener();

    private final IResourceChangeListener resourceListener = this::resourcesChanged;

    private Display display;

    private IssuesPanel panel;

    private SessionActions actions;

    private AnalysisLauncher launcher;

    private CatalogRules rules;

    private ViewSettings settings;

    private Action refresh;

    private Action checkProject;

    private Action runAnalysis;

    private Action chooseServerProject;

    private Action projectSettings;

    private boolean visible = true;

    /** All projects to switch to. */
    private List<ProjectOption> options = List.of();

    private IProject project;

    private ProjectSession session;

    /** The state of the session the panel shows, {@code null} without a session. */
    private SessionState shown;

    private BannerModel notice;

    private Reveal reveal;

    /** What had the focus when the issue to reveal had to be waited for, or {@code null}. */
    private Control waitingFocus;

    @Override
    public void createPartControl(Composite parent)
    {
        SonarqStartup.ensureStarted();
        display = parent.getDisplay();
        SonarqPlugin plugin = SonarqPlugin.getInstance();
        settings = new ViewSettings(plugin.getDialogSettings());
        rules = new CatalogRules(Path.of(plugin.getStateLocation().toOSString()));
        actions = new SessionActions(this);
        launcher = new AnalysisLauncher(display, this::showAnalysis, IssuesView::analysed);
        panel = new IssuesPanel(parent, new IssuesPresenter(rules, Clock.systemDefaultZone()), actions);
        panel.setChoices(settings.choices());
        panel.onChoice(settings::store);
        createMenus();
        createGlobalActions();
        listen();
        readProjects();
        beginWithAnyProject();
        rules.load(false, null, this::updateLater);
        follow();
    }

    private void listen()
    {
        ISelectionService selections = getSite().getWorkbenchWindow().getSelectionService();
        for (String navigator : NAVIGATORS)
        {
            selections.addSelectionListener(navigator, selectionListener);
            selected(selections.getSelection(navigator));
        }
        OpenEditors.getInstance().addListener(editorListener);
        getSite().getPage().addPartListener(partListener);
        ResourcesPlugin.getWorkspace().addResourceChangeListener(resourceListener, IResourceChangeEvent.POST_CHANGE);
    }

    @Override
    public void dispose()
    {
        ISelectionService selections = getSite().getWorkbenchWindow().getSelectionService();
        NAVIGATORS.forEach(navigator -> selections.removeSelectionListener(navigator, selectionListener));
        OpenEditors.getInstance().removeListener(editorListener);
        getSite().getPage().removePartListener(partListener);
        ResourcesPlugin.getWorkspace().removeResourceChangeListener(resourceListener);
        detach();
        if (launcher != null)
        {
            launcher.dispose();
            rules.dispose();
        }
        super.dispose();
    }

    @Override
    public void setFocus()
    {
        panel.setFocus();
    }

    // What the user may do.

    private void createMenus()
    {
        refresh = action(IssuesMessages.Action_Refresh, actions::refresh);
        checkProject = action(IssuesMessages.Action_CheckProject, actions::checkProject);
        runAnalysis = action(Messages.View_RunAnalysis, this::runAnalysis);
        chooseServerProject = action(Messages.View_ServerProject, actions::chooseServerProject);
        projectSettings = action(Messages.View_ProjectSettings, actions::openProjectSettings);
        IMenuManager menu = getViewSite().getActionBars().getMenuManager();
        menu.add(refresh);
        menu.add(checkProject);
        menu.add(runAnalysis);
        menu.add(new Separator());
        menu.add(chooseServerProject);
        menu.add(projectSettings);
        menu.add(action(IssuesMessages.Action_Settings, actions::openSettings));
        MenuManager context = new MenuManager();
        context.setRemoveAllWhenShown(true);
        context.addMenuListener(this::fillContextMenu);
        panel.setContextMenu(context::createContextMenu);
    }

    private static Action action(String text, Runnable task)
    {
        return new Action(text)
        {
            @Override
            public void run()
            {
                task.run();
            }
        };
    }

    private void fillContextMenu(IMenuManager menu)
    {
        MergedIssue issue = panel.getSelectedIssue();
        if (issue == null || shown == null)
        {
            return;
        }
        Action open = action(Messages.View_OpenIssue, () -> actions.openIssue(issue));
        open.setEnabled(issue.path() != null);
        menu.add(open);
        Action suppress = action(IssuesMessages.Action_Suppress, () -> actions.suppress(issue));
        suppress.setEnabled(IssuesPresenter.canSuppress(issue));
        menu.add(suppress);
        menu.add(action(IssuesMessages.Action_Rule, () -> actions.openRule(issue.issue().ruleKey())));
        menu.add(new Separator());
        menu.add(action(Messages.View_CopyIssue, panel::copySelection));
        Action browser = action(Messages.View_OpenInBrowser, () -> actions.openOnServer(issue));
        browser.setEnabled(IssueLinks.page(shown, issue).isPresent());
        menu.add(browser);
    }

    private void createGlobalActions()
    {
        IActionBars bars = getViewSite().getActionBars();
        bars.setGlobalActionHandler(ActionFactory.COPY.getId(), action(Messages.View_CopyIssue, this::copy));
        bars.setGlobalActionHandler(ActionFactory.FIND.getId(),
            action(IssuesMessages.Search_Hint, panel::focusSearch));
        bars.setGlobalActionHandler(ActionFactory.REFRESH.getId(),
            action(IssuesMessages.Action_Refresh, actions::refresh));
        bars.updateActionBars();
    }

    /** Copies the marked text of the field the user is in, otherwise the selected issue. */
    private void copy()
    {
        Control focus = display.getFocusControl();
        if (focus instanceof Text field)
        {
            field.copy();
        }
        else if (focus instanceof StyledText field && field.getSelectionCount() > 0)
        {
            field.copy();
        }
        else
        {
            panel.copySelection();
        }
    }

    // The analysis on the server.

    private void runAnalysis()
    {
        ServerProject wanted = shown != null ? shown.serverProject() : null;
        if (wanted == null)
        {
            showAnalysis(Messages.View_Analysis_NotReady);
            return;
        }
        launcher.launch(project, wanted);
    }

    private void showAnalysis(String text)
    {
        showNotice(new BannerModel(Messages.View_Analysis_Title, text,
            List.of(ViewAction.link(IssuesMessages.Action_Hide, UserCommand.HIDE_NOTICE))));
    }

    private static void analysed(IProject analysed)
    {
        // Without a server a refresh would check the whole project here.
        SessionManager.getInstance().flatMap(manager -> manager.find(analysed))
            .filter(found -> found.state().serverProject() != null).ifPresent(ProjectSession::refresh);
    }

    /**
     * @param newNotice the message above the list, or {@code null} for none
     */
    void showNotice(BannerModel newNotice)
    {
        notice = newNotice;
        updateLater();
    }

    // Which project is shown.

    /**
     * @return the shown project, or {@code null}
     */
    IProject project()
    {
        return project;
    }

    /**
     * @return its session, or {@code null}
     */
    ProjectSession session()
    {
        return session;
    }

    /**
     * @return the state the user sees, or {@code null}. The session may have a newer one already
     */
    SessionState shown()
    {
        return shown;
    }

    /**
     * @param name the name of the project the user chose, not {@code null}
     */
    void chooseProject(String name)
    {
        IProject wanted = ResourcesPlugin.getWorkspace().getRoot().getProject(name);
        follower.choose(wanted);
        // The live analysis moves to this project even if it was shown already.
        SessionManager.getInstance().ifPresent(manager -> manager.show(wanted));
        follow();
    }

    private static List<IProject> projects()
    {
        return SessionManager.getInstance().map(SessionManager::projects).orElse(List.of());
    }

    private void readProjects()
    {
        options = projects().stream().map(open -> new ProjectOption(open.getName(), open.getName())).toList();
    }

    /** Without an open module and a selection: the project of the last time, or the only one. */
    private void beginWithAnyProject()
    {
        if (follower.project() != null)
        {
            return;
        }
        List<IProject> projects = projects();
        projects.stream().filter(open -> open.getName().equals(settings.project())).findFirst()
            .or(() -> projects.size() == 1 ? Optional.of(projects.getFirst()) : Optional.empty())
            .ifPresent(follower::show);
    }

    private void selected(ISelection selection)
    {
        if (!(selection instanceof IStructuredSelection structured))
        {
            return;
        }
        IResource resource = Adapters.adapt(structured.getFirstElement(), IResource.class);
        IProject selected = resource != null ? resource.getProject()
            : Adapters.adapt(structured.getFirstElement(), IProject.class);
        if (selected != null && isSuitable(selected))
        {
            follower.projectSelected(selected);
            follow();
        }
    }

    private static boolean isSuitable(IProject candidate)
    {
        return SessionManager.getInstance().filter(manager -> manager.isSuitable(candidate)).isPresent();
    }

    private void moduleActivated(IFile file)
    {
        if (isSuitable(file.getProject()))
        {
            follower.moduleActivated(file.getProject(), file);
            follow();
        }
    }

    private void resourcesChanged(IResourceChangeEvent event)
    {
        for (IResourceDelta delta : event.getDelta().getAffectedChildren())
        {
            if (delta.getKind() != IResourceDelta.CHANGED
                || (delta.getFlags() & (IResourceDelta.OPEN | IResourceDelta.DESCRIPTION)) != 0)
            {
                display.asyncExec(this::projectsChanged);
                return;
            }
        }
    }

    private void projectsChanged()
    {
        if (!panel.isDisposed())
        {
            readProjects();
            follower.retain(projects());
            beginWithAnyProject();
            follow();
        }
    }

    /** Shows the project of the {@link #follower}, unless the view is hidden. */
    private void follow()
    {
        if (!visible || panel == null || panel.isDisposed())
        {
            return;
        }
        IProject next = follower.project();
        Optional<SessionManager> manager = SessionManager.getInstance();
        ProjectSession present = next == null ? null : manager.flatMap(known -> known.find(next)).orElse(null);
        if (!Objects.equals(next, project) || present != session || session == null)
        {
            detach();
            project = next;
            // Makes the project the active one, so this is not repeated while another one is being edited.
            session = next == null ? null : manager.flatMap(known -> known.show(next)).orElse(null);
            notice = null;
            actions.projectChanged();
            if (session != null)
            {
                session.addListener(sessionListener);
                settings.storeProject(project.getName());
            }
        }
        update();
    }

    private void detach()
    {
        if (session != null)
        {
            session.removeListener(sessionListener);
            session = null;
        }
        shown = null;
        project = null;
    }

    // What is shown.

    /** Shows the present state soon, once for all changes until then. May be called from any thread. */
    private void updateLater()
    {
        if (display.isDisposed() || !updating.compareAndSet(false, true))
        {
            return;
        }
        display.asyncExec(() ->
        {
            updating.set(false);
            if (!panel.isDisposed() && visible)
            {
                update();
            }
        });
    }

    private void update()
    {
        ViewInput input = ViewInput.of(null);
        SessionContents contents = session != null ? session.contents() : null;
        SessionState state = contents != null ? contents.state() : null;
        ProjectIssuesSnapshot issues = contents != null ? contents.issues() : ProjectIssuesSnapshot.EMPTY;
        shown = state;
        if (state != null)
        {
            input = SessionViewMapper.map(state, issues);
            rules.load(state.engine().kind() == EngineStatus.Kind.READY, SessionViewMapper.checkedAt(state, issues),
                this::updateLater);
        }
        if (notice != null)
        {
            input = input.withNotice(notice);
        }
        panel.setInput(input.withProjects(options));
        enableActions(state);
        if (session != null)
        {
            actions.issuesChanged(issues);
            revealIfLoaded(issues);
        }
    }

    private void enableActions(SessionState state)
    {
        BindingState.Kind binding = state != null ? state.binding().kind() : BindingState.Kind.UNKNOWN;
        refresh.setEnabled(binding != BindingState.Kind.WITHOUT_SERVER);
        checkProject.setEnabled(binding == BindingState.Kind.WITHOUT_SERVER && !state.list().isLoading());
        runAnalysis.setEnabled(binding == BindingState.Kind.BOUND);
        chooseServerProject.setEnabled(state != null && state.serverUrl() != null
            && binding != BindingState.Kind.WITHOUT_SERVER);
        projectSettings.setEnabled(state != null);
    }

    // "Show in the list".

    @Override
    public boolean reveal(IFile file, String issueKey)
    {
        if (!isSuitable(file.getProject()))
        {
            return false;
        }
        visible = true;
        if (!file.getProject().equals(follower.project()))
        {
            follower.show(file.getProject());
        }
        Reveal wanted = new Reveal(file.getProjectRelativePath().toString(), issueKey);
        reveal = wanted;
        waitingFocus = null;
        display.timerExec(REVEAL_WAIT, () ->
        {
            if (reveal == wanted)
            {
                reveal = null;
            }
        });
        follow();
        if (reveal != null && isActivePart())
        {
            panel.setFocus();
            waitingFocus = display.getFocusControl();
        }
        return reveal == null;
    }

    private void revealIfLoaded(ProjectIssuesSnapshot issues)
    {
        FileIssues file = reveal != null ? issues.files().get(reveal.path()) : null;
        if (file == null)
        {
            return;
        }
        for (MergedIssue issue : file.issues())
        {
            if (issue.id().value().equals(reveal.key()) && panel.reveal(IssueKey.of(issue)))
            {
                reveal = null;
                focusList();
                return;
            }
        }
    }

    /** The view got the focus before it had the list, but the user may be typing somewhere else by now. */
    private void focusList()
    {
        boolean moved = waitingFocus != null && !waitingFocus.isDisposed() && waitingFocus.isVisible()
            && display.getFocusControl() != waitingFocus;
        waitingFocus = null;
        if (!moved && isActivePart())
        {
            panel.setFocus();
        }
    }

    private boolean isActivePart()
    {
        return getSite().getPage().getActivePart() == this;
    }

    /**
     * An issue to select as soon as the list has it.
     *
     * @param path the project-relative path of its module
     * @param key the value of its identity
     */
    private record Reveal(String path, String key)
    {
    }

    /** Follows the active module. */
    private final class EditorListener implements OpenEditors.Listener
    {
        @Override
        public void opened(EditorDocument editor)
        {
            // Only the active module matters.
        }

        @Override
        public void closed(EditorDocument editor)
        {
            // The project stays.
        }

        @Override
        public void dirtyChanged(EditorDocument editor)
        {
            // The session knows it.
        }

        @Override
        public void activated(EditorDocument editor)
        {
            moduleActivated(editor.file());
        }
    }

    /** Stops the drawing while the view is hidden and catches up afterwards. */
    private final class VisibilityListener implements IPartListener2
    {
        @Override
        public void partVisible(IWorkbenchPartReference reference)
        {
            if (reference.getPart(false) == IssuesView.this)
            {
                visible = true;
                follow();
            }
        }

        @Override
        public void partHidden(IWorkbenchPartReference reference)
        {
            if (reference.getPart(false) == IssuesView.this)
            {
                visible = false;
            }
        }
    }
}
