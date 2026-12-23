/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.binding.BindingProposal;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.live.LiveFailure;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeChoice;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScope;
import ru.jimmo.edt.sonarq.core.serverdata.UnknownScopeReason;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;
import ru.jimmo.edt.sonarq.ui.issues.BannerModel;
import ru.jimmo.edt.sonarq.ui.issues.ChangesProblem;
import ru.jimmo.edt.sonarq.ui.issues.ConnectionStatus;
import ru.jimmo.edt.sonarq.ui.issues.IssuesMessages;
import ru.jimmo.edt.sonarq.ui.issues.LiveStatus;
import ru.jimmo.edt.sonarq.ui.issues.RefreshProgress;
import ru.jimmo.edt.sonarq.ui.issues.ScopeOption;
import ru.jimmo.edt.sonarq.ui.issues.ViewInput;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.ChangesState;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus;
import ru.jimmo.edt.sonarq.ui.session.ListState;
import ru.jimmo.edt.sonarq.ui.session.ScopeState;
import ru.jimmo.edt.sonarq.ui.session.SessionState;

/** Tells the issues view in words what a session knows. */
public final class SessionViewMapper
{
    private static final String AUTOMATIC = "auto"; //$NON-NLS-1$

    private static final String BRANCH = "branch:"; //$NON-NLS-1$

    private static final String MERGE_REQUEST = "request:"; //$NON-NLS-1$

    /** More names than this say nothing in a sentence. */
    private static final int MAX_NAMES = 3;

    private static final long MEGABYTE = 1_000_000;

    /** By number; a key that is not a number comes last. */
    private static final Comparator<MergeRequestInfo> NEWEST_FIRST =
        Comparator.comparing(SessionViewMapper::number, Comparator.reverseOrder())
            .thenComparing(MergeRequestInfo::key);

    private SessionViewMapper()
    {
    }

    /**
     * @param state the state of the session, not {@code null}
     * @param issues its issues, not {@code null}
     * @return what the view shows, without the projects to switch to, never {@code null}
     */
    public static ViewInput map(SessionState state, ProjectIssuesSnapshot issues)
    {
        ListState list = state.list();
        ConnectionStatus connection = connection(state);
        ViewInput input = ViewInput.of(state.project()).withConnection(connection)
            .withScope(shownScope(state.scope().scope()), scopes(state.scope()))
            .withScopeNote(scopeNote(state.scope().scope())).withSnapshot(issues).withOpenFile(state.openFile())
            .withLive(live(state.engine(), state.changes()))
            .withProgress(progress(list, state.engine())).withUncovered(list.uncovered())
            .withModules(state.changes().chosen(), state.changes().skipped());
        // Without access to the project its merge requests, known from before, are nothing to choose from.
        if (!state.scope().candidates().isEmpty() && !isWithoutProject(connection.kind()))
        {
            input = input.withNotice(new BannerModel(IssuesMessages.Banner_ChooseRequest,
                IssuesMessages.Banner_ChooseRequest_Text, List.of()));
        }
        return withChanges(input, state.changes());
    }

    /**
     * @param state the state of the session, not {@code null}
     * @param issues its issues, not {@code null}
     * @return when the shown check of the whole project ended, {@code null} when there is none or the issues are those
     *     of a server
     */
    static Instant checkedAt(SessionState state, ProjectIssuesSnapshot issues)
    {
        return state.binding().kind() == BindingState.Kind.WITHOUT_SERVER ? issues.baseline().loadedAt() : null;
    }

    /** Tells whether the message about the connection has to be seen, whatever else there is to say. */
    private static boolean isWithoutProject(ConnectionStatus.Kind kind)
    {
        return kind == ConnectionStatus.Kind.MISSING || kind == ConnectionStatus.Kind.DENIED
            || kind == ConnectionStatus.Kind.NOT_ANALYSED;
    }

    private static RefreshProgress progress(ListState list, EngineStatus engine)
    {
        if (!list.isLoading())
        {
            return null;
        }
        if (list.progress().installing())
        {
            // The live analysis may be downloading it already; then it knows how far it is.
            return RefreshProgress.preparing(installing(engine));
        }
        return list.stopping() ? RefreshProgress.STOPPING
            : new RefreshProgress(list.progress().loaded(), list.progress().total(), false, null,
                option(list.progress().scope()), list.progress().stage());
    }

    private static ScopeOption option(ScopeChoice choice)
    {
        if (choice == null)
        {
            return null;
        }
        String name = choice.value();
        return choice.kind() == ScopeChoice.Kind.BRANCH ? ScopeOption.branch(BRANCH + name, name)
            : ScopeOption.mergeRequest(MERGE_REQUEST + name, name, name);
    }

    private static ViewInput withChanges(ViewInput input, ChangesState changes)
    {
        if (!changes.calculated())
        {
            return input.withUnknownChanges(ChangesProblem.CALCULATING);
        }
        if (changes.problem() == null && changes.scope().known())
        {
            return input.withChanges(changes.scope());
        }
        ChangesProblem problem = ChangesProblem.of(changes.problem());
        return changes.edited().isEmpty() ? input.withUnknownChanges(problem)
            : input.withEditedOnly(changes.edited(), problem);
    }

    // The connection.

    private static ConnectionStatus connection(SessionState state)
    {
        BindingState binding = state.binding();
        return switch (binding.kind())
        {
            case UNKNOWN -> ConnectionStatus.of(ConnectionStatus.Kind.STARTING);
            case NOT_CONFIGURED -> ConnectionStatus.NOT_CONFIGURED;
            case SEARCHING -> ConnectionStatus.of(ConnectionStatus.Kind.SEARCHING);
            case NONE -> notFound(binding);
            case PROPOSED -> proposed(state.serverUrl(), binding);
            case BOUND -> bound(state);
            case WITHOUT_SERVER -> state.list().failure() == null ? ConnectionStatus.WITHOUT_SERVER
                : ConnectionStatus.failed(ConnectionStatus.Kind.WITHOUT_SERVER, firstLine(state.list()));
        };
    }

    private static ConnectionStatus notFound(BindingState binding)
    {
        if (binding.failure() == FailureKind.NOT_FOUND && binding.proposal() != null
            && !binding.proposal().searchedNames().isEmpty())
        {
            // The server answered the search at this address, so it is the key the user chose that is wrong.
            return ConnectionStatus.failed(ConnectionStatus.Kind.MISSING,
                ServerFailureMessages.headline(FailureKind.NOT_FOUND, binding.subject()));
        }
        if (binding.failure() != null)
        {
            return failed(binding.failure(), binding.subject());
        }
        if (binding.proposal() == null)
        {
            // The search begins as soon as the session is active.
            return ConnectionStatus.of(ConnectionStatus.Kind.STARTING);
        }
        List<String> names = binding.proposal().searchedNames();
        return ConnectionStatus.failed(ConnectionStatus.Kind.NOT_BOUND,
            names.isEmpty() ? null : IssuesMessages.format(IssuesMessages.Binding_NotFound, join(names)));
    }

    private static ConnectionStatus proposed(String server, BindingState binding)
    {
        BindingProposal proposal = binding.proposal();
        String problem = binding.failure() != null
            ? ServerFailureMessages.headline(binding.failure(), binding.subject()) : null;
        if (!proposal.projectKey().isEmpty())
        {
            return new ConnectionStatus(ConnectionStatus.Kind.PROPOSED, server, proposal.projectName(), problem);
        }
        List<String> names = proposal.candidates().stream().map(BindingCandidate::name).toList();
        return ConnectionStatus.failed(ConnectionStatus.Kind.NOT_BOUND,
            problem != null ? problem : IssuesMessages.format(IssuesMessages.Binding_Several, join(names)));
    }

    private static String join(List<String> names)
    {
        String shown = String.join(", ", names.subList(0, Math.min(MAX_NAMES, names.size()))); //$NON-NLS-1$
        return names.size() > MAX_NAMES ? shown + "..." : shown; //$NON-NLS-1$
    }

    private static ConnectionStatus bound(SessionState state)
    {
        ScopeState scope = state.scope();
        if (state.list().failure() == FailureKind.NOT_FOUND && scope.problem() != UnknownScopeReason.EDITION_UNKNOWN)
        {
            // Without the edition nothing was found at the address itself, so another project would not help.
            return ConnectionStatus.failed(ConnectionStatus.Kind.MISSING,
                ServerFailureMessages.headline(FailureKind.NOT_FOUND, state.list().subject()));
        }
        if (state.list().failure() != null)
        {
            return failed(state.list().failure(), state.list().subject());
        }
        if (scope.failure() != null)
        {
            // The list gets the reason with its details as soon as the load has ended.
            return failed(scope.failure(), ""); //$NON-NLS-1$
        }
        if (scope.problem() != null)
        {
            return ConnectionStatus.failed(ConnectionStatus.Kind.FAILED, IssuesMessages.Scope_Unknown);
        }
        return state.binding().failure() == null ? ConnectionStatus.CONNECTED : ConnectionStatus.failed(
            ConnectionStatus.Kind.CONNECTED, ServerFailureMessages.headline(state.binding().failure(),
                state.binding().subject()));
    }

    private static ConnectionStatus failed(FailureKind failure, String subject)
    {
        ConnectionStatus.Kind kind = switch (failure)
        {
            case UNKNOWN_HOST, CONNECTION_REFUSED, TIMEOUT, NETWORK, PROXY_UNREACHABLE, PROXY_AUTHENTICATION,
                PROXY_PASSWORD_BLOCKED, PROXY_SCHEME, PROXY_REFUSED, PROXY_SOCKS, PROXY_ADDRESS,
                PROXY_SETTINGS -> ConnectionStatus.Kind.UNREACHABLE;
            case INVALID_TOKEN, UNAUTHORIZED -> ConnectionStatus.Kind.DENIED;
            case NOT_ANALYSED -> ConnectionStatus.Kind.NOT_ANALYSED;
            case INVALID_URL, URL_WITH_CREDENTIALS, TLS, INTERRUPTED, REDIRECTED, FORBIDDEN, NOT_FOUND,
                BRANCH_NOT_FOUND, ANALYSES_REFUSED, RATE_LIMITED, REJECTED, SERVER_ERROR, NOT_SONARQUBE,
                CERTIFICATE_ISSUER, CERTIFICATE_EXPIRED, CERTIFICATE_NOT_YET_VALID, CERTIFICATE_HOST,
                CERTIFICATE_FILE, OTHER -> ConnectionStatus.Kind.FAILED;
        };
        return ConnectionStatus.failed(kind, ServerFailureMessages.headline(failure, subject));
    }

    /** The check of the whole project explains its failures itself; the rest of the text is for the details. */
    private static String firstLine(ListState list)
    {
        return list.detail().lines().filter(line -> !line.isBlank()).findFirst()
            .orElseGet(() -> ServerFailureMessages.headline(list.failure(), list.subject()));
    }

    // The branch.

    private static ScopeOption shownScope(ServerScope scope)
    {
        if (scope == null)
        {
            return null;
        }
        if (scope.mergeRequest() != null)
        {
            return option(scope.mergeRequest());
        }
        return scope.branch().isEmpty() ? null : ScopeOption.branch(BRANCH + scope.branch(), scope.branch());
    }

    private static ScopeOption option(MergeRequestInfo request)
    {
        return ScopeOption.mergeRequest(MERGE_REQUEST + request.key(), request.key(),
            request.title().isBlank() ? request.branch() : request.title());
    }

    /**
     * The merge requests of the local branch come first, because the user is asked to choose one of them, then the
     * other ones, then the branches. The newest merge requests are above the older ones.
     */
    private static List<ScopeOption> scopes(ScopeState state)
    {
        List<ScopeOption> options = new ArrayList<>();
        if (state.choice() != null)
        {
            options.add(ScopeOption.automatic(AUTOMATIC));
        }
        state.candidates().stream().sorted(NEWEST_FIRST).forEach(request -> options.add(option(request)));
        state.mergeRequests().stream().filter(request -> !state.candidates().contains(request)).sorted(NEWEST_FIRST)
            .forEach(request -> options.add(option(request)));
        state.branches().stream().map(BranchInfo::name)
            .forEach(name -> options.add(ScopeOption.branch(BRANCH + name, name)));
        return options;
    }

    private static BigInteger number(MergeRequestInfo request)
    {
        String key = request.key();
        return key.matches("[0-9]+") ? new BigInteger(key) : BigInteger.ONE.negate(); //$NON-NLS-1$
    }

    /**
     * @param id the {@link ScopeOption#id()} of an option made here, not {@code null}
     * @return what to give to the session, {@code null} for the automatic scope
     */
    public static ScopeChoice choice(String id)
    {
        if (id.startsWith(BRANCH))
        {
            return new ScopeChoice(ScopeChoice.Kind.BRANCH, id.substring(BRANCH.length()));
        }
        return id.startsWith(MERGE_REQUEST)
            ? new ScopeChoice(ScopeChoice.Kind.MERGE_REQUEST, id.substring(MERGE_REQUEST.length())) : null;
    }

    private static String scopeNote(ServerScope scope)
    {
        if (scope == null)
        {
            return null;
        }
        if (scope.choiceDropped())
        {
            return IssuesMessages.Scope_Note_Dropped;
        }
        return switch (scope.reason())
        {
            case BRANCH_NOT_ANALYSED ->
                IssuesMessages.format(IssuesMessages.Scope_Note_NotAnalysed, scope.branch());
            case NO_LOCAL_BRANCH -> IssuesMessages.format(IssuesMessages.Scope_Note_NoBranch, scope.branch());
            case BRANCH_ANALYSED, BRANCH_CHOSEN, MERGE_REQUEST_TARGET, NO_BRANCH_SUPPORT -> null;
        };
    }

    // The live analysis.

    private static LiveStatus live(EngineStatus engine, ChangesState changes)
    {
        return switch (engine.kind())
        {
            case OFF -> switch (engine.offReason())
            {
                case DISABLED -> LiveStatus.DISABLED;
                case NOT_BOUND -> LiveStatus.OFF;
                // It starts by itself with the first change.
                case NO_CHANGES -> ready(engine, changes);
                case OTHER_PROJECT -> new LiveStatus(LiveStatus.Kind.OFF, IssuesMessages.Live_OtherProject);
            };
            case INSTALLING -> new LiveStatus(LiveStatus.Kind.PREPARING, installing(engine));
            case PREPARING -> engine.failure() == null ? LiveStatus.PREPARING
                : new LiveStatus(LiveStatus.Kind.PREPARING,
                    IssuesMessages.format(IssuesMessages.Live_Restarting, reason(engine.failure().reason())));
            case READY -> ready(engine, changes);
            case FAILED -> engine.problem() == EngineStatus.Problem.ENGINE_FILE
                ? new LiveStatus(LiveStatus.Kind.FAILED, problem(engine), true) : LiveStatus.failed(problem(engine));
        };
    }

    private static LiveStatus ready(EngineStatus engine, ChangesState changes)
    {
        List<String> notes = new ArrayList<>();
        if (engine.localRules())
        {
            notes.add(IssuesMessages.Live_LocalRules);
        }
        if (changes.leftOut() > 0)
        {
            notes.add(IssuesMessages.format(IssuesMessages.Live_LeftOut, changes.analysed(), changes.modules()));
        }
        return notes.isEmpty() ? LiveStatus.READY
            : new LiveStatus(LiveStatus.Kind.READY, String.join(". ", notes)); //$NON-NLS-1$
    }

    private static String installing(EngineStatus engine)
    {
        return engine.downloadSize() <= 0 ? IssuesMessages.Live_InstallingStart
            : IssuesMessages.format(IssuesMessages.Live_Installing, engine.downloaded() / MEGABYTE,
                engine.downloadSize() / MEGABYTE);
    }

    /**
     * @param engine a failed engine, not {@code null}
     * @return what happened, one sentence for the user, never {@code null}
     */
    static String problem(EngineStatus engine)
    {
        return switch (engine.problem())
        {
            case INSTALLATION -> IssuesMessages.Live_Failed_Installation;
            case ENGINE_FILE -> IssuesMessages.Live_Failed_EngineFile;
            case MIRROR -> IssuesMessages.Live_Failed_Mirror;
            case CONFIGURATION -> IssuesMessages.Live_Failed_Rules;
            case ENGINE -> engine.failure() != null ? reason(engine.failure().reason())
                : IssuesMessages.Live_Failed_Crashed;
        };
    }

    private static String reason(LiveFailure.Reason reason)
    {
        return switch (reason)
        {
            case LAUNCH_FAILED -> IssuesMessages.Live_Failed_Launch;
            case START_TIMEOUT -> IssuesMessages.Live_Failed_StartTimeout;
            case INITIALIZE_REJECTED, PROTOCOL_ERROR -> IssuesMessages.Live_Failed_Protocol;
            case CRASHED -> IssuesMessages.Live_Failed_Crashed;
            case OUT_OF_MEMORY -> IssuesMessages.Live_Failed_Memory;
            case REQUEST_TIMEOUT -> IssuesMessages.Live_Failed_RequestTimeout;
        };
    }
}
