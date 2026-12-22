/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.List;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.live.LiveFailure;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeChoice;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScope;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;
import ru.jimmo.edt.sonarq.ui.issues.Samples;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.ChangesState;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus;
import ru.jimmo.edt.sonarq.ui.session.ListState;
import ru.jimmo.edt.sonarq.ui.session.ScopeState;
import ru.jimmo.edt.sonarq.ui.session.SessionState;

/** States of an invented session. */
final class SessionSamples
{
    static final String SERVER = "https://sonar.example.com";

    static final MergeRequestInfo REQUEST =
        new MergeRequestInfo("147", "Остатки по складам", "feature", "main", "main", "", "");

    static final MergeRequestInfo OTHER_REQUEST = new MergeRequestInfo("148", "", "feature", "main", "main", "", "");

    static final ServerScope SCOPE = scope(REQUEST, ServerScope.Reason.MERGE_REQUEST_TARGET, false);

    static final BindingState BOUND =
        new BindingState(BindingState.Kind.BOUND, new ProjectBinding("trade key", "", ""), null, null);

    static final EngineStatus READY = new EngineStatus(EngineStatus.Kind.READY, null, null, null, "", 0, 0);

    private SessionSamples()
    {
    }

    static ServerScope scope(MergeRequestInfo request, ServerScope.Reason reason, boolean dropped)
    {
        return new ServerScope("trade key", "main", true, request, reason, "main", dropped);
    }

    static ScopeState scopes(ServerScope scope, ScopeChoice choice, MergeRequestInfo... candidates)
    {
        return new ScopeState(scope, List.of(new BranchInfo("main", true), new BranchInfo("release", false)),
            List.of(REQUEST, OTHER_REQUEST), List.of(candidates), choice, null, null);
    }

    static ListState list(FailureKind failure, String detail)
    {
        return new ListState(failure == null ? ListState.Kind.LOADED : ListState.Kind.STALE, null, failure, detail);
    }

    static ChangesState changes(int modules, int analysed)
    {
        return new ChangesState(true, null, ChangeScope.of(Set.of(Samples.ORDERS, Samples.ORDER)), Set.of(), modules,
            analysed, Set.of(Samples.ORDERS, Samples.ORDER), Set.of());
    }

    static EngineStatus off(EngineStatus.OffReason reason)
    {
        return new EngineStatus(EngineStatus.Kind.OFF, reason, null, null, "", 0, 0);
    }

    static EngineStatus failed(EngineStatus.Problem problem, LiveFailure failure)
    {
        return new EngineStatus(EngineStatus.Kind.FAILED, null, problem, failure, "java.io.IOException: disk", 0, 0);
    }

    static MergeRequestInfo request(String key)
    {
        return new MergeRequestInfo(key, "Доработка " + key, "feature-" + key, "main", "main", "", "");
    }

    /** Nobody works with a server, and the project is not in git; these modules were changed in this session. */
    static SessionState withoutGit(Set<String> edited)
    {
        SessionState state = state(new BindingState(BindingState.Kind.WITHOUT_SERVER, null, null, null),
            new ScopeState(null, List.of(), List.of(), List.of(), null, null, null),
            new ListState(ListState.Kind.EMPTY, null, null, ""), READY);
        ChangesState changes = new ChangesState(true, LocalChanges.Problem.NO_REPOSITORY, ChangeScope.unknown(), edited,
            edited.size(), edited.size(), edited, Set.of());
        return new SessionState(state.project(), null, state.binding(), state.scope(), state.list(), changes,
            state.engine(), null);
    }

    /** Everything works. */
    static SessionState good()
    {
        return state(BOUND, scopes(SCOPE, null), list(null, ""), READY);
    }

    static SessionState state(BindingState binding, ScopeState scope, ListState list, EngineStatus engine)
    {
        return new SessionState("Торговля", SERVER, binding, scope, list, changes(2, 2), engine, Samples.ORDERS);
    }

    static SessionState bound(BindingState binding)
    {
        return state(binding, new ScopeState(null, List.of(), List.of(), List.of(), null, null, null),
            new ListState(ListState.Kind.EMPTY, null, null, ""), off(EngineStatus.OffReason.NOT_BOUND));
    }
}
