/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.serverdata.QualityProfile;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeChoice;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;
import ru.jimmo.edt.sonarq.core.state.IssueMapping;
import ru.jimmo.edt.sonarq.core.state.Layer;
import ru.jimmo.edt.sonarq.core.state.ProjectIssues;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesListener;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus.OffReason;

/**
 * Connects everything the plug-in knows about one workspace project: its binding, the lists of the server, the files
 * the user changed and the live analysis. The result is one {@link SessionState} with one snapshot of the issues.
 *
 * <h2>Threads</h2>
 * <ul>
 * <li><b>The lane of the session</b> runs one task at a time and is the only place where the state is read and
 * changed. Nothing on it waits: no network, no git, no process. All parts of the session
 * ({@link ServerLists}, {@link ChangeScan}, {@link ChangedModules}, {@link EngineControl}, {@link BindingSearch}) live
 * on it, so none of them has locks.</li>
 * <li><b>Background work</b> ({@link Background}) reads files, git and the server on other threads and returns its
 * result to the lane. Per session there are at most: one load of the server, one search for the binding, one scan of
 * git, three reads of texts, one preparation of the engine or refresh of its mirror, one reading or writing of the kept
 * check of the whole project.</li>
 * <li><b>The lane of the issues</b> merges the issues and passes the snapshots on to the markers and annotations.</li>
 * <li><b>The UI thread</b> is not used here at all. {@link EditorFeed} copies the texts of the editors in it.</li>
 * </ul>
 * All public methods may be called from any thread and return at once.
 */
public final class ProjectSession
{
    /** How long to collect signs of a new HEAD, in milliseconds. */
    static final long HEAD_PAUSE = 300;

    private static final String SOURCE_FOLDER = "src"; //$NON-NLS-1$

    private static final String METADATA_SUFFIX = ".mdo"; //$NON-NLS-1$

    private static final String COMMON_MODULES = "CommonModules/"; //$NON-NLS-1$

    private static final String CONFIGURATION = "Configuration/Configuration.mdo"; //$NON-NLS-1$

    private final SessionHost host;

    private final SerialLane lane;

    private final SerialLane issuesLane;

    private final Background background;

    private final ProjectIssues issues;

    private final SuppressionFilter suppressions = new SuppressionFilter();

    private final List<ProjectIssuesListener> projectors = new CopyOnWriteArrayList<>();

    private final List<SessionListener> listeners = new CopyOnWriteArrayList<>();

    private final CompletableFuture<Void> disposed = new CompletableFuture<>();

    private volatile boolean disposing;

    private volatile SessionContents published;

    /** The snapshot the projectors got last, {@code null} before the first one. Used on the lane of the issues only. */
    private ProjectIssuesSnapshot shown;

    // Everything below is used on the lane only.

    private final ServerLists lists;

    private final WholeCheck check;

    private final ChangeScan scan;

    private final ChangedModules modules;

    private final EngineControl engine;

    private final BindingSearch search;

    private final LaneTimer refreshTimer;

    private final LaneTimer headTimer;

    private BindingState binding = BindingState.UNKNOWN;

    /** The settings and the rest of the surroundings, {@code null} until they are read. */
    private Surroundings surroundings;

    private boolean active;

    private boolean readingSurroundings;

    private boolean readSurroundingsAgain;

    /** Grows with every new HEAD, so that a look at HEAD that began before it is recognised. */
    private int headChanges;

    /** The last decision about working without a server as long as it is not stored, else {@code null}. */
    private Boolean withoutServerWanted;

    private boolean storingWithoutServer;

    /** Whether the next look at the surroundings leads to a load in any case. */
    private boolean refreshNow;

    /** The server {@link #binding} belongs to, or {@code null}. */
    private String boundServer;

    /** A binding that was found, but cannot be verified and is therefore not stored; or {@code null}. */
    private ProjectBinding unstored;

    private String openFile;

    private ProjectIssuesSnapshot snapshot = ProjectIssuesSnapshot.EMPTY;

    private boolean publishing;

    /** How many changes of the issues have to arrive in {@link #snapshot} before the state is published. */
    private int awaitedIssues;

    /**
     * Creates a session that does nothing until {@link #start} is called.
     *
     * @param host the workspace project, not {@code null}
     * @param engines provides the live engine, not {@code null}
     * @param slot decides which session may run it, not {@code null}
     * @param scheduler the time and the threads, not {@code null}
     */
    public ProjectSession(SessionHost host, EngineHost engines, EngineSlot slot, SessionScheduler scheduler)
    {
        this(host, engines, slot, scheduler, ChangedModules.LIMIT);
    }

    ProjectSession(SessionHost host, EngineHost engines, EngineSlot slot, SessionScheduler scheduler, int liveLimit)
    {
        this.host = Objects.requireNonNull(host);
        this.lane = new SerialLane(scheduler, ProjectSession::log);
        this.issuesLane = new SerialLane(scheduler, ProjectSession::log);
        this.background = new Background(scheduler, lane);
        this.issues = new ProjectIssues(issuesLane);
        this.published = new SessionContents(SessionState.initial(host.name()), snapshot);
        SessionContext context =
            new SessionContext(host, scheduler, lane, background, issues, this::stateChanged);
        this.lists = new ServerLists(context, new ServerResults());
        this.check = new WholeCheck(context, engines, this::setLayers, this::awaitIssues, this::openModules);
        this.scan = new ChangeScan(context, this::baseBranch, this::changesFound);
        this.modules = new ChangedModules(context, liveLimit, this::workChanged);
        this.engine = new EngineControl(context, engines, slot, modules);
        this.search = new BindingSearch(context, () -> surroundings.settings().serverUrl(), this::bindingFound);
        this.refreshTimer = context.timer(this::refreshByTimer);
        this.headTimer = context.timer(this::readHead);
        issues.addListener(this::issuesChanged);
    }

    private static void log(Throwable failure)
    {
        Platform.getLog(ProjectSession.class).error(String.valueOf(failure.getMessage()), failure);
    }

    // What the view uses.

    /**
     * @return the last published state, never {@code null}
     */
    public SessionState state()
    {
        return published.state();
    }

    /**
     * @return the last published issues, never {@code null}
     */
    public ProjectIssuesSnapshot issues()
    {
        return published.issues();
    }

    /**
     * @return the state and the issues that belong together, as published last, never {@code null}
     */
    public SessionContents contents()
    {
        return published;
    }

    /**
     * @param listener gets every state from now on, not {@code null}
     */
    public void addListener(SessionListener listener)
    {
        listeners.add(listener);
    }

    /**
     * @param listener the listener to remove, not {@code null}
     */
    public void removeListener(SessionListener listener)
    {
        listeners.remove(listener);
    }

    /**
     * Shows what is on the disk at once: the binding, and the list of issues loaded last. Asks nobody else, unless the
     * session is active.
     */
    public void start()
    {
        post(this::readSurroundings);
    }

    /**
     * Begins the real work: somebody looks at the project now. Asks the server, looks for changed files and analyses
     * them. Calling it again changes nothing.
     */
    public void activate()
    {
        post(() ->
        {
            if (active)
            {
                return;
            }
            active = true;
            if (surroundings == null)
            {
                readSurroundings();
            }
            else
            {
                goOn();
            }
        });
    }

    /**
     * Loads everything again now, whatever failed before. Without a server the whole project is checked instead. A
     * running load or check is not started twice.
     */
    public void refresh()
    {
        post(() ->
        {
            // Decided now: the check may have ended when the surroundings are read, and another one would follow it.
            if (binding.kind() == BindingState.Kind.WITHOUT_SERVER && check.isRunning())
            {
                return;
            }
            active = true;
            refreshNow = true;
            readSurroundings();
        });
    }

    /**
     * Stops the running load of the lists or the running check of the whole project. The earlier list stays.
     */
    public void cancelRefresh()
    {
        post(() ->
        {
            lists.cancelLoad();
            check.cancel();
        });
    }

    /**
     * Checks the whole project on this computer; the result takes the place of the list of a server. Does nothing
     * unless the user works without a server.
     */
    public void checkWholeProject()
    {
        post(() ->
        {
            if (binding.kind() == BindingState.Kind.WITHOUT_SERVER)
            {
                startCheck();
            }
        });
    }

    /**
     * Uses the project the user was asked about.
     *
     * @param shown the state with the {@linkplain BindingState#proposal() proposal} the user saw, not {@code null}.
     *     When there is another one by now, nothing happens
     */
    public void confirmBinding(SessionState shown)
    {
        post(() ->
        {
            if (binding.kind() == BindingState.Kind.PROPOSED && binding.proposal().equals(shown.binding().proposal())
                && isServer(shown.serverUrl()) && !binding.proposal().projectKey().isEmpty())
            {
                search.bind(binding.proposal().projectKey(), binding.proposal().prefixCheck().prefix(), binding);
            }
        });
    }

    /**
     * Uses a project the user chose. Remembered in the workspace; nothing is written to the project.
     *
     * @param serverUrl the server it was chosen from, not {@code null}. When the settings name another one by now,
     *     nothing happens
     * @param projectKey the key of the SonarQube project, not {@code null}
     */
    public void chooseBinding(String serverUrl, String projectKey)
    {
        post(() ->
        {
            if (isServer(serverUrl))
            {
                search.bind(projectKey, null, binding);
            }
        });
    }

    /**
     * Records the decision to work without a server, or takes it back. Remembered for this project.
     *
     * @param withoutServer whether to work without a server
     */
    public void workWithoutServer(boolean withoutServer)
    {
        post(() ->
        {
            withoutServerWanted = withoutServer;
            storeWithoutServer();
        });
    }

    /**
     * Shows another branch or merge request until another branch is checked out.
     *
     * @param project the SonarQube project the branch or merge request is one of, not {@code null}. When the session
     *     works with another one by now, nothing happens
     * @param choice the choice, or {@code null} for the automatic scope
     */
    public void chooseScope(ServerProject project, ScopeChoice choice)
    {
        post(() ->
        {
            if (binding.kind() == BindingState.Kind.BOUND && binding.binding().equals(project.binding())
                && isServer(project.serverUrl()))
            {
                lists.choose(choice);
            }
        });
    }

    /** Tries the live analysis again after it failed. */
    public void retryLive()
    {
        post(engine::retry);
    }

    /**
     * Stops the live engine and the check of the whole project, because the downloaded engine is to be deleted. The
     * live engine is installed and started again when it is needed. An engine file of the user is left alone.
     */
    void stopDownloadedEngine()
    {
        post(() ->
        {
            if (surroundings != null && surroundings.settings().executable() == null)
            {
                check.cancel();
                engine.interrupt();
            }
        });
    }

    // What the workspace tells.

    /**
     * Reads the settings and the binding again. To be called when any of them may have changed. The list is loaded
     * again after a failure and with another token, certificate or timeout.
     */
    public void settingsChanged()
    {
        post(this::readSurroundings);
    }

    /**
     * Records the text of an open editor: when it is opened, edited, saved or its changes are dropped.
     *
     * @param path the project-relative path, not {@code null}
     * @param text the text, not {@code null}
     * @param unsaved whether it differs from the saved one
     */
    public void editorChanged(String path, String text, boolean unsaved)
    {
        post(() -> modules.editorChanged(path, SourceText.of(text), unsaved));
    }

    /**
     * @param path the project-relative path of a closed module, not {@code null}
     */
    public void editorClosed(String path)
    {
        post(() ->
        {
            modules.editorClosed(path);
            if (path.equals(openFile))
            {
                setOpenFile(null);
            }
        });
    }

    /**
     * @param path the project-relative path of the module the user works in, or {@code null} for none in this project
     */
    public void editorActivated(String path)
    {
        post(() -> setOpenFile(path));
    }

    /**
     * Records that files were written, created, moved or deleted on the disk.
     *
     * @param changes the changed modules and metadata, not {@code null}
     */
    public void filesChanged(FileChanges changes)
    {
        Set<String> paths = changes.paths();
        post(() ->
        {
            List<String> metadata = paths.stream().filter(path -> path.endsWith(METADATA_SUFFIX)).toList();
            if (metadata.size() < paths.size())
            {
                modules.saved(changes.only(path -> !path.endsWith(METADATA_SUFFIX)));
            }
            boolean structure = changes.structure();
            if (structure || !metadata.isEmpty())
            {
                engine.metadataChanged(structure || metadata.stream()
                    .anyMatch(path -> path.contains(COMMON_MODULES) || path.endsWith(CONFIGURATION)));
            }
            if (active)
            {
                scan.filesChanged(paths);
            }
        });
    }

    /**
     * Looks whether another commit or branch was checked out. Cheap, so it may be called for any sign of it.
     */
    public void headMayHaveChanged()
    {
        post(() -> headTimer.startUnlessRunning(HEAD_PAUSE));
    }

    /**
     * @param projector gets the snapshots without suppressed issues on the lane of the issues, the present one first,
     *     not {@code null}
     */
    public void addProjector(ProjectIssuesListener projector)
    {
        if (disposing)
        {
            return;
        }
        issuesLane.execute(() ->
        {
            projectors.add(projector);
            if (shown != null)
            {
                projector.issuesChanged(shown, shown.files().keySet());
            }
        });
    }

    /**
     * Ends the session: cancels everything and stops the engine.
     *
     * @return completed when the process of the engine has ended and nothing runs on the lanes any more, never
     *     {@code null}
     */
    public CompletableFuture<Void> dispose()
    {
        if (!disposing)
        {
            disposing = true;
            background.close();
            lane.execute(this::end);
        }
        return disposed;
    }

    /**
     * @return the client of the engine, for {@link EngineSlot#setActive}
     */
    EngineSlot.Client engineClient()
    {
        return engine;
    }

    // The rest runs on the lane.

    private boolean isServer(String serverUrl)
    {
        return surroundings != null && serverUrl != null && serverUrl.equals(surroundings.settings().serverUrl());
    }

    private void startCheck()
    {
        ChangeScope changed = modules.state().scope();
        check.start(changed.known() ? changed.paths() : null);
    }

    private void post(Runnable task)
    {
        lane.execute(() ->
        {
            if (!disposing)
            {
                task.run();
            }
        });
    }

    private void end()
    {
        search.cancel();
        lists.cancel();
        check.close();
        scan.stop();
        modules.cancelReads();
        refreshTimer.cancel();
        headTimer.cancel();
        engine.close().whenComplete((result, failure) ->
        {
            issuesLane.close();
            lane.close();
            disposed.complete(null);
        });
    }

    /** Stores the decisions one after another, so that the last one stays. */
    private void storeWithoutServer()
    {
        if (storingWithoutServer)
        {
            return;
        }
        boolean stored = withoutServerWanted;
        withoutServerWanted = null;
        storingWithoutServer = true;
        background.run(monitor ->
        {
            host.storeWithoutServer(stored);
            return null;
        }, (result, failure) ->
        {
            storingWithoutServer = false;
            if (withoutServerWanted != null)
            {
                storeWithoutServer();
            }
            else
            {
                readSurroundings();
            }
        });
    }

    private void readSurroundings()
    {
        if (readingSurroundings)
        {
            readSurroundingsAgain = true;
            return;
        }
        readingSurroundings = true;
        int seen = headChanges;
        background.run(monitor ->
        {
            Path folder = host.folder();
            GitHead head = GitHead.read(folder).orElse(null);
            SessionSettings settings = host.settings();
            boolean withSourceFolder = Files.isDirectory(folder.resolve(SOURCE_FOLDER));
            return new Surroundings(settings, host.server().revision(), host.storedBinding(settings.serverUrl()),
                head, withSourceFolder);
        }, (read, failure) ->
        {
            readingSurroundings = false;
            if (readSurroundingsAgain)
            {
                readSurroundingsAgain = false;
                readSurroundings();
            }
            else if (disposing)
            {
                return;
            }
            else if (failure != null)
            {
                log(failure);
            }
            else
            {
                surroundingsRead(read, seen);
            }
        });
    }

    private void surroundingsRead(Surroundings found, int seenHeadChanges)
    {
        Surroundings before = surroundings;
        GitHead newHead = found.head();
        Surroundings read = found.withHead(before != null ? before.head()
            : newHead != null ? newHead : GitHead.NONE);
        SessionSettings settings = read.settings();
        if (read.binding().isConfigured() || !Objects.equals(boundServer, settings.serverUrl()))
        {
            unstored = null;
        }
        else if (unstored != null)
        {
            read = read.withBinding(unstored);
        }
        surroundings = read;
        engine.setSettings(settings, read.source(host.folder()));
        planRefresh(before == null || before.settings().refreshMillis() != settings.refreshMillis());
        boolean load = refreshNow;
        refreshNow = false;
        boolean anew = before == null || !read.hasSameBinding(before);
        boolean otherAccess = before != null && !read.access().equals(before.access());
        if (anew || !binding.isDecided())
        {
            rebind(anew || load || otherAccess);
        }
        else if (load || active && (otherAccess || lists.hasFailed()))
        {
            if (binding.kind() == BindingState.Kind.BOUND)
            {
                // Forgets that another project could not be chosen.
                binding = BindingState.bound(binding.binding());
            }
            if (otherAccess)
            {
                lists.reload();
            }
            else
            {
                lists.load();
            }
        }
        updatePermissions();
        if (newHead != null)
        {
            headRead(newHead, seenHeadChanges);
        }
        if (load && binding.isDecided())
        {
            scan.request();
        }
        if (load && binding.kind() == BindingState.Kind.WITHOUT_SERVER)
        {
            startCheck();
        }
        stateChanged();
    }

    /**
     * Uses the stored binding, or finds out what else there is.
     *
     * @param anew whether to search again even if a search runs or has found something to choose from
     */
    private void rebind(boolean anew)
    {
        SessionSettings settings = surroundings.settings();
        if (settings.withoutServer())
        {
            use(BindingState.WITHOUT_SERVER);
        }
        else if (settings.serverUrl() == null)
        {
            use(BindingState.NOT_CONFIGURED);
        }
        else if (surroundings.binding().isConfigured())
        {
            use(BindingState.bound(surroundings.binding()));
        }
        else if (!active)
        {
            use(BindingState.NONE);
        }
        else if (anew || binding.kind() != BindingState.Kind.PROPOSED
            && binding.kind() != BindingState.Kind.SEARCHING)
        {
            use(BindingState.SEARCHING);
            search.search();
        }
    }

    /** Continues when the session becomes active. */
    private void goOn()
    {
        if (binding.kind() == BindingState.Kind.BOUND)
        {
            lists.load();
        }
        else if (!binding.isDecided())
        {
            rebind(false);
        }
        updatePermissions();
        if (binding.isDecided())
        {
            scan.request();
        }
        stateChanged();
    }

    private void bindingFound(BindingState found)
    {
        if (found.kind() == BindingState.Kind.BOUND && found.failure() == null)
        {
            surroundings = surroundings.withBinding(found.binding());
            unstored = found.binding();
            use(found);
        }
        else
        {
            binding = found;
        }
        updatePermissions();
        stateChanged();
    }

    /** Starts from the beginning with another binding, unless it is the same one. */
    private void use(BindingState next)
    {
        String server = surroundings.settings().serverUrl();
        if (binding.kind() == next.kind() && Objects.equals(binding.binding(), next.binding())
            && Objects.equals(boundServer, server))
        {
            return;
        }
        boundServer = server;
        search.cancel();
        boolean wasDecided = binding.isDecided();
        binding = next;
        if (!wasDecided && !next.isDecided())
        {
            return;
        }
        lists.unbind();
        check.reset();
        engine.forgetRules();
        String projectKey = host.name();
        String prefix = ""; //$NON-NLS-1$
        if (next.kind() == BindingState.Kind.BOUND)
        {
            projectKey = next.binding().projectKey();
            prefix = next.binding().pathPrefix();
        }
        issues.bind(next.isDecided() ? new IssueMapping(projectKey, prefix) : null);
        String directory = prefix.isEmpty() || prefix.endsWith("/") ? prefix : prefix + '/'; //$NON-NLS-1$
        modules.setOpenLive(next.kind() == BindingState.Kind.WITHOUT_SERVER);
        modules.reset(surroundings.withSourceFolder() ? SOURCE_FOLDER + '/' : "", //$NON-NLS-1$
            projectKey + ':' + directory);
        if (next.kind() == BindingState.Kind.BOUND)
        {
            check.discardKept();
            lists.bind(server, next.binding(), surroundings.head().branch());
            if (active)
            {
                lists.load();
            }
            else
            {
                lists.showCached();
            }
        }
        else if (next.kind() == BindingState.Kind.WITHOUT_SERVER)
        {
            engine.setRules(null);
            check.restore();
        }
        if (active && next.isDecided())
        {
            scan.request();
        }
        awaitIssues();
    }

    private void updatePermissions()
    {
        OffReason reason = null;
        if (!surroundings.settings().liveAnalysis())
        {
            reason = OffReason.DISABLED;
        }
        else if (!active || !binding.isDecided())
        {
            reason = OffReason.NOT_BOUND;
        }
        modules.setLive(reason == null);
        engine.setForbidden(reason);
    }

    private void setOpenFile(String path)
    {
        openFile = path;
        modules.setActive(path);
        stateChanged();
    }

    private void planRefresh(boolean changed)
    {
        long period = surroundings.settings().refreshMillis();
        if (period <= 0)
        {
            refreshTimer.cancel();
        }
        else if (changed)
        {
            refreshTimer.restart(period);
        }
    }

    private void refreshByTimer()
    {
        planRefresh(true);
        lists.loadUnlessPaused();
        readHead();
    }

    private void readHead()
    {
        if (surroundings == null)
        {
            return;
        }
        Path folder = host.folder();
        int seen = headChanges;
        background.run(monitor -> GitHead.read(folder), (head, failure) ->
        {
            if (failure == null)
            {
                head.ifPresent(found -> headRead(found, seen));
            }
        });
    }

    /**
     * Takes what a look at HEAD found. When HEAD changed after the look began, the result may be the older one, so a
     * different one is only a reason to look again.
     *
     * @param head what was found
     * @param seenHeadChanges {@link #headChanges} when the look began
     */
    private void headRead(GitHead head, int seenHeadChanges)
    {
        if (seenHeadChanges == headChanges)
        {
            headRead(head);
        }
        else if (!head.equals(surroundings.head()))
        {
            readHead();
        }
    }

    /**
     * Compares HEAD with the last known one. After a commit, a pull or a rebase only the changes are looked for again
     * and the list is refreshed; another branch means other issues and other files.
     *
     * @return whether another branch was checked out
     */
    private boolean headRead(GitHead head)
    {
        GitHead before = surroundings.head();
        if (head.equals(before))
        {
            return false;
        }
        surroundings = surroundings.withHead(head);
        headChanges++;
        boolean switched = !head.isSameCheckout(before);
        if (switched)
        {
            issues.checkoutChanged();
            lists.checkoutChanged(head.branch());
            check.checkoutChanged();
            modules.restart();
            awaitIssues();
            if (!active)
            {
                lists.showCached();
            }
        }
        if (active)
        {
            if (switched)
            {
                lists.load();
            }
            else
            {
                lists.loadUnlessPaused();
            }
            scan.comparisonChanged();
        }
        stateChanged();
        return switched;
    }

    /** The branch the changes are compared with: that of the settings, else what the server says. */
    private String baseBranch()
    {
        ProjectBinding settings = binding.binding() != null ? binding.binding() : surroundings.binding();
        if (!settings.baseBranch().isEmpty())
        {
            return settings.baseBranch();
        }
        return lists.scope().scope() != null ? lists.scope().scope().baseBranch() : ""; //$NON-NLS-1$
    }

    private void changesFound(ChangeScan.Result result)
    {
        // After a switch another scan is on its way, but this one may have seen the files of both branches.
        if (result.head().isEmpty() || !headRead(result.head().get()))
        {
            modules.setChanges(result.changes(), result.saved());
        }
    }

    private void setLayers(Map<Layer, OldTexts> layers)
    {
        modules.setLayers(layers);
        awaitIssues();
    }

    private Set<String> openModules()
    {
        return modules.openPaths();
    }

    private void workChanged()
    {
        engine.update();
    }

    private void issuesChanged(ProjectIssuesSnapshot merged, Set<String> changedPaths)
    {
        ProjectIssuesSnapshot visible = suppressions.apply(merged, changedPaths);
        shown = visible;
        projectors.forEach(projector -> projector.issuesChanged(visible, changedPaths));
        lane.execute(() ->
        {
            snapshot = visible;
            stateChanged();
        });
    }

    /**
     * Publishes nothing until the issues changed by the running task are in {@link #snapshot}. They come by way of the
     * other lane, and until then the issues of one branch or project would stand beside the name of another.
     */
    private void awaitIssues()
    {
        awaitedIssues++;
        issuesLane.execute(() -> lane.execute(() ->
        {
            awaitedIssues--;
            stateChanged();
        }));
    }

    /** Publishes once for all changes of the running task. */
    private void stateChanged()
    {
        if (!publishing)
        {
            publishing = true;
            lane.execute(this::publish);
        }
    }

    private void publish()
    {
        publishing = false;
        if (awaitedIssues > 0)
        {
            return;
        }
        SessionState state = new SessionState(host.name(),
            surroundings != null ? surroundings.settings().serverUrl() : null, binding, lists.scope(),
            binding.kind() == BindingState.Kind.WITHOUT_SERVER ? check.list() : lists.list(), modules.state(),
            engine.status(), openFile);
        SessionContents last = published;
        if (disposing || last.issues() == snapshot && last.state().equals(state))
        {
            return;
        }
        published = new SessionContents(state, snapshot);
        for (SessionListener listener : listeners)
        {
            try
            {
                listener.sessionChanged(state, snapshot);
            }
            catch (RuntimeException e)
            {
                log(e);
            }
        }
    }

    /** Passes on what the server tells. */
    private final class ServerResults implements ServerLists.Listener
    {
        private String lastBase;

        @Override
        public void layersChanged(Map<Layer, OldTexts> layers)
        {
            setLayers(layers);
        }

        @Override
        public void scopeChanged()
        {
            String base = baseBranch();
            if (active && !base.equals(lastBase))
            {
                lastBase = base;
                scan.request();
            }
            stateChanged();
        }

        @Override
        public void profileKnown(QualityProfile profile)
        {
            engine.setRules(profile);
        }

        @Override
        public void profileUnavailable()
        {
            engine.rulesUnavailable();
        }

        @Override
        public void loadFinished()
        {
            if (active)
            {
                scan.request();
            }
        }
    }

    /**
     * What a session finds around it.
     *
     * @param settings the settings
     * @param access the {@linkplain ServerAccess#revision() revision} of the token and the like
     * @param binding the stored binding, possibly not configured
     * @param head what is checked out; {@code null} when it could not be read now
     * @param withSourceFolder whether the project has a folder for its sources
     */
    private record Surroundings(SessionSettings settings, Object access, ProjectBinding binding, GitHead head,
        boolean withSourceFolder)
    {
        Surroundings withHead(GitHead newHead)
        {
            return new Surroundings(settings, access, binding, newHead, withSourceFolder);
        }

        Surroundings withBinding(ProjectBinding newBinding)
        {
            return new Surroundings(settings, access, newBinding, head, withSourceFolder);
        }

        boolean hasSameBinding(Surroundings other)
        {
            return Objects.equals(binding, other.binding)
                && Objects.equals(settings.serverUrl(), other.settings.serverUrl())
                && settings.withoutServer() == other.settings.withoutServer();
        }

        Path source(Path folder)
        {
            return withSourceFolder ? folder.resolve(SOURCE_FOLDER) : folder;
        }
    }
}
