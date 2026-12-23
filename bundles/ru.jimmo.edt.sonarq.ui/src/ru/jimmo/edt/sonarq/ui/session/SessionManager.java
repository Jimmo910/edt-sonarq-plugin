/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Predicate;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.IResourceChangeListener;
import org.eclipse.core.resources.IResourceDelta;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IEclipsePreferences.IPreferenceChangeListener;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jgit.events.ListenerHandle;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IWindowListener;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchWindow;

import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.editors.OpenEditors;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;

/**
 * Creates the sessions of the workspace when they are needed, tells them what happens in the workspace, and ends them.
 *
 * <p>A session begins when a view shows its project ({@link #show}) or one of its modules is opened in an editor.
 * Nothing begins within the first seconds after the start of EDT. Then projects with a stored binding get theirs, but
 * only with the issues loaded last time, for the markers; editors that were open count as opened now. So do projects
 * with a stored binding that are opened, imported or bound later.
 *
 * <p>Another HEAD is looked for when a window of EDT is activated, which is what happens after a command in a
 * terminal or another git client; when JGit reports changed references, as after every operation of EGit; before every
 * scan of git; and together with the automatic refresh. Files of the repository are not watched: a watcher would cost
 * a thread per repository and tell nothing more.
 *
 * <p>All methods may be called from any thread, except for those of {@link EditorFeed.Target}.
 */
public final class SessionManager implements EditorFeed.Target
{
    /** How long to leave the start of EDT alone, in milliseconds. */
    private static final long RESTORE_DELAY = 3_000;

    /** How long to collect changed settings, in milliseconds. */
    private static final long SETTINGS_PAUSE = 300;

    private static final Duration STOP_BUDGET = Duration.ofSeconds(3);

    /** How long to wait for the processes that have to be killed at the end. */
    private static final Duration KILL_BUDGET = Duration.ofMillis(500);

    private static final String MODULE = "bsl"; //$NON-NLS-1$

    private static final String METADATA = "mdo"; //$NON-NLS-1$

    /** Where a project keeps the settings of this plug-in, the binding among them. */
    private static final String PROJECT_SETTINGS = SonarqPlugin.PLUGIN_ID + ".prefs"; //$NON-NLS-1$

    private static final IPath PROJECT_SETTINGS_FILE =
        IPath.fromPortableString(".settings/" + PROJECT_SETTINGS); //$NON-NLS-1$

    /** The beginning of the natures EDT gives to configurations, extensions and external objects. */
    private static final String NATURES = "com._1c.g5.v8.dt."; //$NON-NLS-1$

    private static SessionManager instance;

    /** Closes what belongs to the workbench; {@code null} without one. */
    private static Runnable workbenchClosing;

    private final Predicate<IProject> suitable;

    private final Function<IProject, SessionHost> hosts;

    private final EngineRegistry engines;

    private final SessionScheduler scheduler;

    private final Display display;

    private final EngineSlot slot;

    /** Guarded by {@code this}, as everything below. */
    private final Map<IProject, Entry> sessions = new HashMap<>();

    /** The sessions of closed projects that have not ended yet; each is completed when it has. */
    private final Set<CompletableFuture<Void>> ending = new HashSet<>();

    private IProject activeProject;

    private SessionScheduler.Timer settingsTimer;

    private boolean closed;

    /** Whether the start of EDT is over, so that projects with a stored binding get their sessions. */
    private boolean restored;

    private ListenerHandle references;

    private final IResourceChangeListener resourceListener = this::resourcesChanged;

    private final IPreferenceChangeListener preferenceListener = event -> settingsChanged();

    /**
     * Creates a manager without sessions.
     *
     * @param suitable tells whether an open project may have a session, not {@code null}
     * @param hosts gives the host of such a project, not {@code null}
     * @param engines provides the live engine, not {@code null}
     * @param scheduler the time and the threads, not {@code null}
     * @param display the display of the workbench, or {@code null} without one
     */
    SessionManager(Predicate<IProject> suitable, Function<IProject, SessionHost> hosts, EngineHost engines,
        SessionScheduler scheduler, Display display)
    {
        this.suitable = suitable;
        this.hosts = hosts;
        this.engines = new EngineRegistry(engines);
        this.scheduler = scheduler;
        this.display = display;
        this.slot = new EngineSlot(scheduler);
    }

    /**
     * @return the manager of the workbench, empty before its start and after its end
     */
    public static synchronized Optional<SessionManager> getInstance()
    {
        return Optional.ofNullable(instance);
    }

    /**
     * Starts the sessions of the workbench, unless they are started already. Must be called in the UI thread, after
     * the editors are watched.
     *
     * @param workbench the running workbench, not {@code null}
     */
    public static synchronized void start(IWorkbench workbench)
    {
        if (instance != null)
        {
            return;
        }
        Path state = Path.of(SonarqPlugin.getInstance().getStateLocation().toOSString());
        ServerCaches caches = new ServerCaches(state.resolve("server")); //$NON-NLS-1$
        CheckStore checks = new CheckStore(state.resolve("checks")); //$NON-NLS-1$
        SessionThreads threads = new SessionThreads();
        Display display = workbench.getDisplay();
        SessionManager manager = new SessionManager(SessionManager::isOneC,
            project -> new WorkspaceHost(project, Path.of(project.getLocation().toOSString()), caches, checks),
            new InstalledEngine(state), threads, display);
        manager.install();
        EditorFeed feed = new EditorFeed(manager, threads, task ->
        {
            if (!display.isDisposed())
            {
                display.asyncExec(task);
            }
        });
        IWindowListener windows = new WindowWatch(manager);
        workbench.addWindowListener(windows);
        threads.schedule(() ->
        {
            manager.restore();
            if (!display.isDisposed())
            {
                display.asyncExec(() -> OpenEditors.getInstance().addListener(feed));
            }
        }, RESTORE_DELAY);
        instance = manager;
        workbenchClosing = () ->
        {
            Runnable uninstall = () ->
            {
                workbench.removeWindowListener(windows);
                OpenEditors.getInstance().removeListener(feed);
                feed.stop();
            };
            if (display.isDisposed() || display.getThread() == Thread.currentThread())
            {
                uninstall.run();
            }
            else
            {
                display.asyncExec(uninstall);
            }
            manager.close(STOP_BUDGET);
            threads.close(Duration.ofSeconds(1));
        };
    }

    /** Ends all sessions of the workbench; takes a few seconds at most. */
    public static void stop()
    {
        Runnable closing;
        synchronized (SessionManager.class)
        {
            closing = workbenchClosing;
            workbenchClosing = null;
            instance = null;
        }
        if (closing != null)
        {
            closing.run();
        }
    }

    /**
     * Gives the session of a project a view shows, and makes this project the active one: only it runs a live engine.
     *
     * @param project the project, not {@code null}
     * @return the session, already working; empty when the project is closed or is not one of 1C
     */
    public Optional<ProjectSession> show(IProject project)
    {
        Optional<ProjectSession> session = open(project);
        session.ifPresent(opened ->
        {
            opened.activate();
            setActive(project);
        });
        return session;
    }

    /**
     * @return the open projects that may have a session, in alphabetical order, never {@code null}
     */
    public List<IProject> projects()
    {
        return Arrays.stream(ResourcesPlugin.getWorkspace().getRoot().getProjects()).filter(this::isSuitable).toList();
    }

    /**
     * @param project the project, not {@code null}
     * @return whether it may have a session: it is open and one of 1C
     */
    public boolean isSuitable(IProject project)
    {
        return project.isAccessible() && project.getLocation() != null && suitable.test(project);
    }

    /**
     * @param project the project, not {@code null}
     * @return its session, empty when nobody needed one yet
     */
    public synchronized Optional<ProjectSession> find(IProject project)
    {
        return Optional.ofNullable(sessions.get(project)).map(Entry::session);
    }

    /** Lets all sessions read the settings again, for example because the token was changed. */
    public synchronized void settingsChanged()
    {
        if (closed)
        {
            return;
        }
        if (settingsTimer != null)
        {
            settingsTimer.cancel();
        }
        settingsTimer = scheduler.schedule(() ->
        {
            all().forEach(ProjectSession::settingsChanged);
            // Markers may be wanted only now, and another server may have other bindings.
            openBound(List.of(ResourcesPlugin.getWorkspace().getRoot().getProjects()));
        }, SETTINGS_PAUSE);
    }

    /**
     * Asks the sessions to stop the downloaded engine and its download, without waiting for the end. A session prepares
     * the engine again when it needs one.
     */
    public void stopDownloadedEngines()
    {
        all().forEach(ProjectSession::stopDownloadedEngine);
    }

    void headMayHaveChanged()
    {
        all().forEach(ProjectSession::headMayHaveChanged);
    }

    /** Begins to listen to the workspace. */
    synchronized void install()
    {
        ResourcesPlugin.getWorkspace().addResourceChangeListener(resourceListener, IResourceChangeEvent.POST_CHANGE
            | IResourceChangeEvent.PRE_CLOSE | IResourceChangeEvent.PRE_DELETE);
        InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID).addPreferenceChangeListener(preferenceListener);
        references = Repository.getGlobalListenerList().addRefsChangedListener(event -> headMayHaveChanged());
    }

    /** Shows the issues loaded last time for all projects with a stored binding, if markers are wanted. */
    void restore()
    {
        synchronized (this)
        {
            restored = true;
        }
        openBound(List.of(ResourcesPlugin.getWorkspace().getRoot().getProjects()));
    }

    /**
     * Begins the sessions of the projects with a stored binding, if markers are wanted. Does nothing during the start
     * of EDT. Reads files, so it must not be called in the middle of a workspace operation.
     */
    private void openBound(List<IProject> projects)
    {
        synchronized (this)
        {
            if (!restored || closed)
            {
                return;
            }
        }
        if (!Platform.getPreferencesService().getBoolean(SonarqPlugin.PLUGIN_ID,
            PreferenceConstants.PREF_SHOW_MARKERS, true, null))
        {
            return;
        }
        ProjectBindingStore bindings = new ProjectBindingStore();
        for (IProject project : projects)
        {
            if (project.isAccessible() && find(project).isEmpty() && bindings.load(project).isConfigured())
            {
                open(project);
            }
        }
    }

    /**
     * Ends all sessions and stops listening. Waits also for the sessions of projects closed shortly before. Engines
     * that are left when the time is over are killed here.
     *
     * @param budget the longest time to wait for the sessions, not {@code null}
     * @return whether everything ended in time
     */
    boolean close(Duration budget)
    {
        List<Entry> open;
        List<CompletableFuture<Void>> ends;
        synchronized (this)
        {
            closed = true;
            open = List.copyOf(sessions.values());
            sessions.clear();
            ends = new ArrayList<>(ending);
            if (references != null)
            {
                references.remove();
            }
            if (settingsTimer != null)
            {
                settingsTimer.cancel();
            }
        }
        ResourcesPlugin.getWorkspace().removeResourceChangeListener(resourceListener);
        InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID).removePreferenceChangeListener(preferenceListener);
        slot.close();
        open.forEach(entry -> ends.add(end(entry)));
        try
        {
            CompletableFuture.allOf(ends.toArray(CompletableFuture[]::new)).get(budget.toMillis(),
                TimeUnit.MILLISECONDS);
            return true;
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            return false;
        }
        catch (ExecutionException | TimeoutException e)
        {
            Platform.getLog(SessionManager.class).warn("The sessions did not end in time", e); //$NON-NLS-1$
            return false;
        }
        finally
        {
            engines.closeAll(KILL_BUDGET);
        }
    }

    private synchronized List<ProjectSession> all()
    {
        return sessions.values().stream().map(Entry::session).toList();
    }

    private synchronized Optional<ProjectSession> open(IProject project)
    {
        Entry known = sessions.get(project);
        if (known != null)
        {
            return Optional.of(known.session());
        }
        if (closed || !isSuitable(project))
        {
            return Optional.empty();
        }
        ProjectSession session = new ProjectSession(hosts.apply(project), engines, slot, scheduler);
        sessions.put(project, new Entry(session, new IssueOutputs(project, session, scheduler, display)));
        session.start();
        return Optional.of(session);
    }

    private static boolean isOneC(IProject project)
    {
        try
        {
            return Arrays.stream(project.getDescription().getNatureIds()).anyMatch(id -> id.startsWith(NATURES));
        }
        catch (CoreException e)
        {
            // Closed meanwhile.
            return false;
        }
    }

    private CompletableFuture<Void> end(Entry entry)
    {
        entry.outputs().dispose();
        return entry.session().dispose();
    }

    private void close(IProject project)
    {
        Entry entry;
        CompletableFuture<Void> ended = new CompletableFuture<>();
        synchronized (this)
        {
            entry = sessions.remove(project);
            if (entry != null)
            {
                ending.add(ended);
            }
            if (project.equals(activeProject))
            {
                activeProject = null;
                slot.setActive(null);
            }
        }
        if (entry != null)
        {
            // Nobody waits here: this is called in the middle of a workspace operation.
            end(entry).whenComplete((result, failure) ->
            {
                synchronized (this)
                {
                    ending.remove(ended);
                }
                ended.complete(null);
            });
        }
    }

    /**
     * Makes a project with a session the active one.
     *
     * @return whether it was not before
     */
    private boolean setActive(IProject project)
    {
        ProjectSession before = null;
        synchronized (this)
        {
            Entry entry = sessions.get(project);
            if (entry == null || project.equals(activeProject))
            {
                return false;
            }
            if (activeProject != null && sessions.containsKey(activeProject))
            {
                before = sessions.get(activeProject).session();
            }
            activeProject = project;
            slot.setActive(entry.session().engineClient());
        }
        if (before != null)
        {
            before.editorActivated(null);
        }
        return true;
    }

    @Override
    public void changed(IFile file, String text, boolean unsaved)
    {
        open(file.getProject()).ifPresent(session ->
        {
            session.activate();
            session.editorChanged(path(file), text, unsaved);
            // Nobody tells of an activation when the user goes on typing where he was.
            if (unsaved && setActive(file.getProject()))
            {
                session.editorActivated(path(file));
            }
        });
    }

    @Override
    public void closed(IFile file)
    {
        find(file.getProject()).ifPresent(session -> session.editorClosed(path(file)));
    }

    @Override
    public void activated(IFile file)
    {
        show(file.getProject()).ifPresent(session -> session.editorActivated(path(file)));
    }

    private static String path(IFile file)
    {
        return file.getProjectRelativePath().toString();
    }

    private void resourcesChanged(IResourceChangeEvent event)
    {
        if (event.getType() != IResourceChangeEvent.POST_CHANGE)
        {
            if (event.getResource() instanceof IProject project)
            {
                close(project);
            }
            return;
        }
        List<IProject> appeared = new ArrayList<>();
        for (IResourceDelta delta : event.getDelta().getAffectedChildren())
        {
            if (!(delta.getResource() instanceof IProject project))
            {
                continue;
            }
            if (project.isAccessible())
            {
                Optional<ProjectSession> session = find(project);
                session.ifPresent(known -> pass(delta, known));
                if (session.isEmpty() && mayBeBoundNow(delta))
                {
                    appeared.add(project);
                }
            }
            else
            {
                // An editor that was still open may have begun a session while the project was being closed.
                close(project);
            }
        }
        if (!appeared.isEmpty())
        {
            scheduler.execute(() -> openBound(appeared));
        }
    }

    /** Tells whether a project was opened or imported, became one of 1C, or got its binding, perhaps through git. */
    private static boolean mayBeBoundNow(IResourceDelta delta)
    {
        return delta.getKind() == IResourceDelta.ADDED
            || (delta.getFlags() & (IResourceDelta.OPEN | IResourceDelta.DESCRIPTION)) != 0
            || delta.findMember(PROJECT_SETTINGS_FILE) != null;
    }

    /** Collects the changed modules and metadata; must be quick, because a save waits for it. */
    private void pass(IResourceDelta delta, ProjectSession session)
    {
        Set<String> written = new HashSet<>();
        Set<String> deleted = new HashSet<>();
        Map<String, String> moved = new HashMap<>();
        boolean[] structure = new boolean[1];
        try
        {
            delta.accept(change ->
            {
                IResource resource = change.getResource();
                if (resource.getType() != IResource.FILE)
                {
                    return true;
                }
                if (PROJECT_SETTINGS.equals(resource.getName()))
                {
                    settingsChanged();
                }
                int content = IResourceDelta.CONTENT | IResourceDelta.REPLACED | IResourceDelta.ENCODING;
                boolean exists = change.getKind() == IResourceDelta.CHANGED;
                if (Set.of(MODULE, METADATA).contains(String.valueOf(resource.getFileExtension()))
                    && (!exists || (change.getFlags() & content) != 0))
                {
                    String path = resource.getProjectRelativePath().toString();
                    boolean isMoved = (change.getFlags() & IResourceDelta.MOVED_FROM) != 0
                        && resource.getProject().getFullPath().isPrefixOf(change.getMovedFromPath());
                    if (change.getKind() == IResourceDelta.REMOVED)
                    {
                        deleted.add(path);
                    }
                    else if (isMoved)
                    {
                        moved.put(path, change.getMovedFromPath().removeFirstSegments(1).toString());
                    }
                    else
                    {
                        written.add(path);
                    }
                    structure[0] |= !exists;
                }
                return false;
            });
        }
        catch (CoreException e)
        {
            Platform.getLog(SessionManager.class).warn(e.getMessage(), e);
        }
        deleted.removeAll(moved.values());
        if (!written.isEmpty() || !deleted.isEmpty() || !moved.isEmpty())
        {
            session.filesChanged(new FileChanges(written, deleted, moved, structure[0]));
        }
    }

    /**
     * A session with what shows its issues.
     *
     * @param session the session
     * @param outputs shows its issues
     */
    private record Entry(ProjectSession session, IssueOutputs outputs)
    {
    }

    /** Notices that the user comes back to EDT. */
    private static final class WindowWatch implements IWindowListener
    {
        private final SessionManager manager;

        WindowWatch(SessionManager manager)
        {
            this.manager = manager;
        }

        @Override
        public void windowActivated(IWorkbenchWindow window)
        {
            manager.headMayHaveChanged();
        }

        @Override
        public void windowDeactivated(IWorkbenchWindow window)
        {
            // Nothing to look for.
        }

        @Override
        public void windowClosed(IWorkbenchWindow window)
        {
            // The editors report themselves.
        }

        @Override
        public void windowOpened(IWorkbenchWindow window)
        {
            // The editors report themselves.
        }
    }
}
