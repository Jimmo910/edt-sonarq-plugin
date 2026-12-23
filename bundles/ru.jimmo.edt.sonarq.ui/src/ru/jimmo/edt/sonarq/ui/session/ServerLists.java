/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.FailureNote;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.serverdata.LoadedIssues;
import ru.jimmo.edt.sonarq.core.serverdata.LoadedLayer;
import ru.jimmo.edt.sonarq.core.serverdata.QualityProfile;
import ru.jimmo.edt.sonarq.core.serverdata.QualityProfileLoader;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeChoice;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeRequest;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeResolution;
import ru.jimmo.edt.sonarq.core.serverdata.ServerCapabilities;
import ru.jimmo.edt.sonarq.core.serverdata.ServerDataCache;
import ru.jimmo.edt.sonarq.core.serverdata.ServerIssuesLoader;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScope;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScopeResolver;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.core.state.Acceptance;
import ru.jimmo.edt.sonarq.core.state.IssueMapping;
import ru.jimmo.edt.sonarq.core.state.Layer;
import ru.jimmo.edt.sonarq.core.state.ProjectIssues;
import ru.jimmo.edt.sonarq.core.state.RefreshTicket;
import ru.jimmo.edt.sonarq.ui.session.Background.Cancellation;

/**
 * Loads the scope, the issues and the quality profile of the server for one session.
 *
 * <p>There is at most one load at a time. A request with the same inputs joins the running load, one with other inputs
 * cancels it and starts when it has really ended. After a failure that may pass by itself the load is repeated with
 * growing pauses; the user's own request does not wait for them.
 *
 * <p>The scope and the lists change together: while another branch is being loaded, and when that is cancelled or
 * fails, the state names the branch whose issues are shown.
 *
 * <p>Must be used on the lane of the session.
 */
final class ServerLists
{
    private static final long FIRST_RETRY = 60_000;

    private static final long LONGEST_RETRY = 30 * 60_000L;

    private final SessionContext context;

    private final Listener listener;

    private final Map<Layer, OldTexts> layers = new EnumMap<>(Layer.class);

    private final Backoff backoff = new Backoff(FIRST_RETRY, LONGEST_RETRY);

    private final LaneTimer retry;

    /** What to load, {@code null} when the project is not bound. */
    private Inputs inputs;

    private Run run;

    /** Whether to load once more after the running load. */
    private boolean again;

    /** Whether the lists on the disk have not been looked at for these inputs. */
    private boolean cacheWanted;

    /** The time before which nothing is loaded without a request of the user. */
    private long pauseUntil;

    /** The scope of the lists in use, or without lists the one being loaded. */
    private ScopeState scope = ScopeState.UNKNOWN;

    /** Whether the listener got the profile, or knows that there is none. */
    private boolean profileTold;

    private ListState list = ListState.EMPTY;

    /**
     * @param context the session, not {@code null}
     * @param listener gets the results, not {@code null}
     */
    ServerLists(SessionContext context, Listener listener)
    {
        this.context = context;
        this.listener = listener;
        this.retry = context.timer(this::load);
        this.pauseUntil = context.scheduler().now();
    }

    ScopeState scope()
    {
        return scope;
    }

    ListState list()
    {
        return list;
    }

    /**
     * Starts to work for a SonarQube project; everything of an earlier one is forgotten. Loads nothing yet.
     *
     * @param serverUrl the address of the server, not {@code null}
     * @param binding the binding, not {@code null}
     * @param localBranch the checked-out branch, or {@code null}
     */
    void bind(String serverUrl, ProjectBinding binding, String localBranch)
    {
        unbind();
        inputs = new Inputs(serverUrl, binding, localBranch, null);
        cacheWanted = true;
    }

    /** Stops the work and forgets everything. */
    void unbind()
    {
        cancel();
        inputs = null;
        layers.clear();
        profileTold = false;
        scope = ScopeState.UNKNOWN;
        list = ListState.EMPTY;
        backoff.succeeded();
        pauseUntil = context.scheduler().now();
    }

    /** Stops the running load and the timer. */
    void cancel()
    {
        retry.cancel();
        again = false;
        if (run != null)
        {
            run.cancellation.cancel();
        }
    }

    /** Stops the running load for the user: the scope and the lists before it stay, also for the next refresh. */
    void cancelLoad()
    {
        if (run == null || run.cacheOnly)
        {
            return;
        }
        cancel();
        if (inputs != null)
        {
            inputs = inputs.withChoice(scope.choice());
        }
    }

    /**
     * Takes note that another branch was checked out. {@link ProjectIssues#checkoutChanged()} was called already.
     *
     * @param localBranch the branch, or {@code null}
     */
    void checkoutChanged(String localBranch)
    {
        if (inputs == null)
        {
            return;
        }
        inputs = new Inputs(inputs.serverUrl(), inputs.binding(), localBranch, null);
        cacheWanted = true;
        if (run != null)
        {
            run.cancellation.cancel();
            again |= !run.cacheOnly;
        }
        scope = scope.withChoice(null).withoutMergeRequest();
        if (list.kind() != ListState.Kind.EMPTY)
        {
            list = list.withKind(ListState.Kind.STALE);
        }
        if (layers.remove(Layer.MERGE_REQUEST) != null)
        {
            listener.layersChanged(Map.copyOf(layers));
        }
    }

    /**
     * Loads what the user chose; it is used when it is there.
     *
     * @param choice the choice, or {@code null} for the automatic scope
     */
    void choose(ScopeChoice choice)
    {
        if (inputs == null)
        {
            return;
        }
        inputs = inputs.withChoice(choice);
        load();
    }

    /** Shows the lists of the last session without asking the server. */
    void showCached()
    {
        if (inputs != null && cacheWanted && run == null)
        {
            start(true);
        }
    }

    /** Loads now, or joins the running load. */
    void load()
    {
        if (inputs == null)
        {
            return;
        }
        retry.cancel();
        if (run == null)
        {
            start(false);
        }
        else if (run.cancellation.isCanceled() || run.cacheOnly)
        {
            again = true;
        }
        else if (!run.inputs.equals(inputs))
        {
            run.cancellation.cancel();
            again = true;
        }
    }

    /** Loads with another token or certificate: a running load uses the old one, and earlier failures do not count. */
    void reload()
    {
        if (run != null && !run.cacheOnly)
        {
            run.cancellation.cancel();
            // It may not have come to show the lists on the disk.
            cacheWanted |= layers.isEmpty();
        }
        backoff.succeeded();
        pauseUntil = context.scheduler().now();
        load();
    }

    /**
     * @return whether the last load failed
     */
    boolean hasFailed()
    {
        return list.failure() != null || scope.problem() != null;
    }

    /** Loads unless the last failure is too fresh; then the repetition is planned already. */
    void loadUnlessPaused()
    {
        if (context.scheduler().now() >= pauseUntil)
        {
            load();
        }
    }

    private void start(boolean cacheOnly)
    {
        Run started = new Run(inputs, cacheOnly, cacheWanted);
        cacheWanted = false;
        run = started;
        if (!cacheOnly)
        {
            list = list.loading(0, 0, otherScope(started));
        }
        context.stateChanged().run();
        context.background().run(started.cancellation, monitor -> work(started, monitor),
            (loaded, failure) -> finished(started, loaded, failure));
    }

    /** Runs in the background. Returns {@code null} when there is no scope to load. */
    private LoadedIssues work(Run current, Cancellation monitor) throws SonarServerException
    {
        ServerAccess server = context.host().server();
        String projectKey = current.inputs.binding().projectKey();
        ServerDataCache cache = server.cache(current.inputs.serverUrl());
        LoadedIssues cached = null;
        ServerScope cachedScope = null;
        if (current.cacheFirst)
        {
            cachedScope = cache.scope(projectKey, current.inputs.request().branch()).orElse(null);
            cached = cachedScope != null ? readCached(cache, cachedScope) : null;
        }
        ServerScope knownScope = cachedScope;
        LoadedIssues known = cached;
        post(current, () -> cachedRead(current, cache, knownScope, known));
        if (current.cacheOnly)
        {
            return null;
        }

        // The address in the settings may be another one already, although the session was not told yet.
        SonarConnection connection = server.connection()
            .filter(found -> found.baseUrl().equals(current.inputs.serverUrl())).orElseThrow(
                () -> new SonarServerException(FailureKind.INVALID_URL, "No such server address", null)); //$NON-NLS-1$
        IServerDataClient client = server.client(connection);
        QualityProfileLoader profiles = new QualityProfileLoader(client, cache);
        profiles.cached(projectKey).ifPresent(profile -> post(current, () -> profileKnown(profile)));
        ServerCapabilities capabilities =
            RequestCancellation.callWith(monitor, () -> ServerCapabilities.read(client, projectKey));
        ScopeResolution resolution = ServerScopeResolver.resolve(capabilities, current.inputs.request());
        post(current, () -> resolved(current, capabilities, resolution));
        ServerScope resolved = switch (resolution)
        {
            case ScopeResolution.Resolved found -> found.scope();
            case ScopeResolution.ChoiceNeeded needed -> needed.withoutMergeRequest();
            case ScopeResolution.Unknown unknown -> null;
        };
        if (resolved == null && mayPass(capabilities.failure()))
        {
            // The server does not answer now; another request would only wait for the same timeout.
            post(current, this::profileFailed);
            return null;
        }
        loadProfile(current, profiles, projectKey, monitor);
        if (resolved == null)
        {
            return null;
        }
        return new ServerIssuesLoader(client, cache).load(resolved, (loaded, total) -> post(current, () ->
        {
            list = list.loading(loaded, total, otherScope(current));
            context.stateChanged().run();
        }), monitor);
    }

    private static LoadedIssues readCached(ServerDataCache cache, ServerScope scope)
    {
        Optional<LoadedLayer> baseline = cache.issues(scope.baseline());
        return baseline.map(layer -> new LoadedIssues(scope, layer,
            scope.mergeRequestScope().flatMap(cache::issues).orElse(null))).orElse(null);
    }

    private void loadProfile(Run current, QualityProfileLoader profiles, String projectKey, Cancellation monitor)
        throws SonarServerException
    {
        try
        {
            QualityProfile profile = profiles.load(projectKey, monitor).orElse(null);
            post(current, () -> profileKnown(profile));
        }
        catch (SonarServerException e)
        {
            if (e.getKind() == FailureKind.INTERRUPTED)
            {
                throw e;
            }
            post(current, this::profileFailed);
        }
    }

    private void profileKnown(QualityProfile profile)
    {
        profileTold = true;
        listener.profileKnown(profile);
    }

    /** No load brings the profile now, so nobody may wait for it: the cached one is used, if there is one. */
    private void profileFailed()
    {
        if (profileTold || inputs == null)
        {
            return;
        }
        Inputs wanted = inputs;
        context.background().run(monitor -> QualityProfileLoader.cached(
            context.host().server().cache(wanted.serverUrl()), wanted.binding().projectKey()).orElse(null),
            (profile, failure) ->
            {
                if (profileTold || inputs == null || !inputs.isSameProject(wanted))
                {
                    return;
                }
                if (profile != null)
                {
                    profileKnown(profile);
                }
                else
                {
                    listener.profileUnavailable();
                }
            });
    }

    /** Takes the answer about the scope: at once when no other list is shown, else together with its lists. */
    private void resolved(Run current, ServerCapabilities capabilities, ScopeResolution resolution)
    {
        if (resolution instanceof ScopeResolution.Unknown)
        {
            current.scopeNote = capabilities.note();
            use(scope.with(capabilities, resolution));
            return;
        }
        ScopeState next = scope.withChoice(current.inputs.choice()).with(capabilities, resolution);
        if (layers.isEmpty() || scope.hasListsOf(next.scope()))
        {
            // The chosen branch may be gone from the server; then the header must not go on naming it.
            scope = next;
            list = list.loading(0, 0, otherScope(current));
            use(next);
        }
        else
        {
            scope = scope.withoutProblem();
            current.next = next;
            list = list.loading(0, 0, otherScope(current));
            context.stateChanged().run();
        }
    }

    /** What a load brings instead of the scope in use, {@code null} when it is the same one or not known yet. */
    private ScopeChoice otherScope(Run current)
    {
        if (current.next != null)
        {
            ServerScope next = current.next.scope();
            return next.mergeRequest() != null
                ? new ScopeChoice(ScopeChoice.Kind.MERGE_REQUEST, next.mergeRequest().key())
                : new ScopeChoice(ScopeChoice.Kind.BRANCH, next.branch());
        }
        ScopeChoice choice = current.inputs.choice();
        return Objects.equals(choice, scope.choice()) ? null : choice;
    }

    private void use(ScopeState newScope)
    {
        scope = newScope;
        listener.scopeChanged();
    }

    /** Brings a step of a load to the lane; it is dropped when the load was replaced meanwhile. */
    private void post(Run current, Runnable step)
    {
        context.lane().execute(() ->
        {
            if (run == current && !current.cancellation.isCanceled())
            {
                step.run();
            }
        });
    }

    /** Shows what was on the disk. The tickets of the load are taken after that, so that its results win. */
    private void cachedRead(Run current, ServerDataCache cache, ServerScope cachedScope, LoadedIssues cached)
    {
        ProjectIssues issues = context.issues();
        boolean usable = cachedScope != null
            && (cached != null || layers.isEmpty() || scope.hasListsOf(cachedScope));
        if (usable)
        {
            scope = scope.withCached(cachedScope);
        }
        if (cached != null)
        {
            accept(cache, Layer.BASELINE, issues.startRefresh(Layer.BASELINE), cached.baseline());
            if (cached.mergeRequest() != null)
            {
                accept(cache, Layer.MERGE_REQUEST, issues.startRefresh(Layer.MERGE_REQUEST), cached.mergeRequest());
            }
            list = list.withKind(ListState.Kind.CACHED);
            listener.layersChanged(Map.copyOf(layers));
        }
        if (usable)
        {
            listener.scopeChanged();
        }
        if (!current.cacheOnly)
        {
            current.cache = cache;
            current.baseline = issues.startRefresh(Layer.BASELINE);
            current.mergeRequest = issues.startRefresh(Layer.MERGE_REQUEST);
        }
        context.stateChanged().run();
    }

    private void finished(Run ended, LoadedIssues loaded, Exception failure)
    {
        run = null;
        list = list.idle();
        boolean cancelled = ended.cancellation.isCanceled();
        if (!cancelled && !ended.cacheOnly)
        {
            if (failure != null)
            {
                failed(ended, kindOf(failure), noteOf(failure));
            }
            else if (loaded == null)
            {
                failed(ended, scope.failure(), ended.scopeNote);
            }
            else
            {
                accept(ended, loaded);
            }
        }
        else if (!cancelled && failure != null)
        {
            log(failure);
        }
        else if (cancelled && !again && !ended.cacheOnly)
        {
            profileFailed();
        }
        if (again)
        {
            again = false;
            load();
        }
        else if (cancelled && ended.cacheOnly)
        {
            showCached();
        }
        else if (!cancelled && !ended.cacheOnly)
        {
            listener.loadFinished();
        }
        context.stateChanged().run();
    }

    static FailureKind kindOf(Exception failure)
    {
        if (failure instanceof SonarServerException server)
        {
            return server.getKind();
        }
        log(failure);
        return FailureKind.OTHER;
    }

    private static void log(Exception failure)
    {
        Platform.getLog(ServerLists.class).error(failure.getMessage(), failure);
    }

    static FailureNote noteOf(Exception failure)
    {
        return failure instanceof SonarServerException server ? FailureNote.of(server)
            : new FailureNote("", Objects.requireNonNullElse(failure.getMessage(), "")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private void failed(Run ended, FailureKind kind, FailureNote note)
    {
        if (ended.baseline != null)
        {
            context.issues().failRefresh(ended.baseline);
            context.issues().failRefresh(ended.mergeRequest);
        }
        profileFailed();
        list = ListState.finished(kind, true, note);
        planRetry(kind);
    }

    private void accept(Run ended, LoadedIssues loaded)
    {
        if (ended.next != null)
        {
            ServerScope next = ended.next.scope();
            boolean sameBranch = scope.scope() != null && scope.scope().baseline().equals(next.baseline());
            if (!loaded.baseline().isLoaded() && !sameBranch)
            {
                // The issues of a merge request alone must not stand beside those of another branch.
                failed(ended, Objects.requireNonNullElse(loaded.baseline().failure(), FailureKind.OTHER),
                    loaded.baseline().note());
                return;
            }
            if (loaded.mergeRequest() != null && !loaded.mergeRequest().isLoaded())
            {
                dropMergeRequest();
            }
            scope = ended.next;
        }
        boolean baselineTaken = accept(ended.cache, Layer.BASELINE, ended.baseline, loaded.baseline());
        boolean mergeRequestTaken = true;
        LoadedLayer failed = loaded.baseline();
        if (loaded.mergeRequest() == null)
        {
            dropMergeRequest();
        }
        else
        {
            mergeRequestTaken = accept(ended.cache, Layer.MERGE_REQUEST, ended.mergeRequest, loaded.mergeRequest());
            failed = failed.failure() != null ? failed : loaded.mergeRequest();
        }
        FailureKind failure = failed.failure();
        list = ListState.finished(failure, failure != null || !baselineTaken || !mergeRequestTaken,
            failed.note());
        planRetry(failure);
        listener.layersChanged(Map.copyOf(layers));
        if (ended.next != null)
        {
            listener.scopeChanged();
        }
        store(ended, loaded, baselineTaken, mergeRequestTaken);
    }

    private void dropMergeRequest()
    {
        context.issues().clearMergeRequest();
        layers.remove(Layer.MERGE_REQUEST);
    }

    /** Returns whether the list is in use now. */
    private boolean accept(ServerDataCache cache, Layer layer, RefreshTicket ticket, LoadedLayer loaded)
    {
        if (!loaded.isLoaded())
        {
            context.issues().failRefresh(ticket);
            return false;
        }
        if (context.issues().acceptRefresh(ticket, loaded.issues()) != Acceptance.ACCEPTED)
        {
            return false;
        }
        layers.put(layer, new LayerTexts(loaded, mapping(), context.host().server(), inputs.serverUrl(), cache,
            context.host().folder()));
        return true;
    }

    private IssueMapping mapping()
    {
        return new IssueMapping(inputs.binding().projectKey(), inputs.binding().pathPrefix());
    }

    /** Keeps the accepted lists for the next start. The scope a user chose is not the one to start with. */
    private void store(Run ended, LoadedIssues loaded, boolean baseline, boolean mergeRequest)
    {
        context.background().run(monitor ->
        {
            if (baseline)
            {
                ended.cache.storeIssues(loaded.baseline());
            }
            if (mergeRequest && loaded.mergeRequest() != null)
            {
                ended.cache.storeIssues(loaded.mergeRequest());
            }
            if (ended.inputs.choice() == null)
            {
                ended.cache.storeScope(ended.inputs.request().branch(), loaded.scope());
            }
            return null;
        }, (result, failure) ->
        {
            // The next refresh writes again.
        });
    }

    private void planRetry(FailureKind failure)
    {
        long now = context.scheduler().now();
        if (failure == null)
        {
            backoff.succeeded();
            pauseUntil = now;
        }
        else if (mayPass(failure))
        {
            long pause = backoff.failed();
            pauseUntil = now + pause;
            retry.restart(pause);
        }
    }

    /**
     * @param failure the failure, or {@code null}
     * @return whether the same request may succeed later without a change of the settings
     */
    static boolean mayPass(FailureKind failure)
    {
        if (failure == null)
        {
            return false;
        }
        return switch (failure)
        {
            case UNKNOWN_HOST, CONNECTION_REFUSED, TIMEOUT, TLS, NETWORK, RATE_LIMITED, SERVER_ERROR, NOT_SONARQUBE,
                PROXY_UNREACHABLE, PROXY_REFUSED, PROXY_SETTINGS, CERTIFICATE_ISSUER, CERTIFICATE_EXPIRED,
                CERTIFICATE_NOT_YET_VALID, CERTIFICATE_HOST, CERTIFICATE_FILE, OTHER -> true;
            // A wrong password that is sent again and again may lock the account.
            case INVALID_URL, URL_WITH_CREDENTIALS, INVALID_TOKEN, INTERRUPTED, REDIRECTED, UNAUTHORIZED, FORBIDDEN,
                NOT_FOUND, BRANCH_NOT_FOUND, NOT_ANALYSED, ANALYSES_REFUSED, REJECTED, PROXY_AUTHENTICATION,
                PROXY_PASSWORD_BLOCKED, PROXY_SCHEME, PROXY_SOCKS, PROXY_ADDRESS -> false;
        };
    }

    /** Gets the results on the lane. */
    interface Listener
    {
        /**
         * @param layers the lists in use, not {@code null}
         */
        void layersChanged(Map<Layer, OldTexts> layers);

        /** The scope, and with it the base branch, may be another one. */
        void scopeChanged();

        /**
         * @param profile the profile, the cached one first, or {@code null} when the server has none for BSL
         */
        void profileKnown(QualityProfile profile);

        /** The server did not give the profile, and there is no cached one; it may still come later. */
        void profileUnavailable();

        /** A load ended, with or without success, and no other one follows. */
        void loadFinished();
    }

    /**
     * What a load depends on.
     *
     * @param serverUrl the address of the server
     * @param binding the binding
     * @param localBranch the checked-out branch, or {@code null}
     * @param choice the choice of the user, or {@code null}
     */
    private record Inputs(String serverUrl, ProjectBinding binding, String localBranch, ScopeChoice choice)
    {
        Inputs
        {
            Objects.requireNonNull(serverUrl);
            Objects.requireNonNull(binding);
        }

        Inputs withChoice(ScopeChoice newChoice)
        {
            return new Inputs(serverUrl, binding, localBranch, newChoice);
        }

        boolean isSameProject(Inputs other)
        {
            return serverUrl.equals(other.serverUrl) && binding.equals(other.binding);
        }

        ScopeRequest request()
        {
            return new ScopeRequest(binding.projectKey(), localBranch, binding.branchOverride(), choice);
        }
    }

    /** One load. The mutable fields are used on the lane only. */
    private static final class Run
    {
        private final Cancellation cancellation = new Cancellation();

        private final Inputs inputs;

        private final boolean cacheOnly;

        private final boolean cacheFirst;

        private ServerDataCache cache;

        private RefreshTicket baseline;

        private RefreshTicket mergeRequest;

        /** Why the scope is not known. */
        private FailureNote scopeNote = FailureNote.NONE;

        /** The scope to use together with the lists, {@code null} when it is in use already. */
        private ScopeState next;

        Run(Inputs inputs, boolean cacheOnly, boolean cacheFirst)
        {
            this.inputs = inputs;
            this.cacheOnly = cacheOnly;
            this.cacheFirst = cacheFirst;
        }
    }
}
