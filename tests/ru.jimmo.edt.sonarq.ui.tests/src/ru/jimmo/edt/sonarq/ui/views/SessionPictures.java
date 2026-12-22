/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.binding.BindingConfidence;
import ru.jimmo.edt.sonarq.core.binding.BindingProposal;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.LiveMode;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScope;
import ru.jimmo.edt.sonarq.core.state.LayerStatus;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.issues.Samples;
import ru.jimmo.edt.sonarq.ui.issues.ViewInput;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus;
import ru.jimmo.edt.sonarq.ui.session.ListState;
import ru.jimmo.edt.sonarq.ui.session.SessionState;

/** The input of the issues view for states of a session, for the pictures. */
public final class SessionPictures
{
    private SessionPictures()
    {
    }

    /** The inputs by the names of their pictures. */
    public static Map<String, ViewInput> inputs()
    {
        ProjectIssuesSnapshot full = Samples.input().snapshot();
        Map<String, ViewInput> inputs = new LinkedHashMap<>();
        inputs.put("50-session-good", SessionViewMapper.map(SessionSamples.good(), full));
        SessionState off = SessionSamples.state(SessionSamples.BOUND,
            SessionSamples.scopes(SessionSamples.SCOPE, null), SessionSamples.list(null, ""),
            SessionSamples.off(EngineStatus.OffReason.DISABLED));
        inputs.put("51-session-live-off", SessionViewMapper.map(off, Samples.snapshot(Samples.loaded(5), List.of(),
            List.of(Samples.goods()))));
        BindingState alone = new BindingState(BindingState.Kind.WITHOUT_SERVER, null, null, null);
        inputs.put("52-session-checked", SessionViewMapper.map(SessionSamples.state(alone,
            SessionSamples.scopes(null, null), SessionSamples.list(null, ""), SessionSamples.READY), full));
        inputs.put("53-session-installing", SessionViewMapper.map(SessionSamples.state(alone,
            SessionSamples.scopes(null, null), new ListState(ListState.Kind.EMPTY, null, null, ""),
            new EngineStatus(EngineStatus.Kind.INSTALLING, null, null, null, "", 45_000_000, 170_000_000)),
            ProjectIssuesSnapshot.EMPTY));
        inputs.put("54-session-not-analysed", SessionViewMapper.map(SessionSamples.state(SessionSamples.BOUND,
            SessionSamples.scopes(
                SessionSamples.scope(null, ServerScope.Reason.BRANCH_NOT_ANALYSED, false), null,
                SessionSamples.REQUEST, SessionSamples.OTHER_REQUEST),
            SessionSamples.list(null, ""), SessionSamples.READY), full));
        inputs.put("55-session-forbidden", SessionViewMapper.map(SessionSamples.state(SessionSamples.BOUND,
            SessionSamples.scopes(null, null), SessionSamples.list(FailureKind.FORBIDDEN, ""),
            SessionSamples.off(EngineStatus.OffReason.NO_CHANGES)), ProjectIssuesSnapshot.EMPTY));
        inputs.put("59-session-several-projects",
            SessionViewMapper.map(SessionSamples.bound(new BindingState(BindingState.Kind.PROPOSED, null,
                BindingProposal.undecided(BindingConfidence.AMBIGUOUS,
                    List.of(new BindingCandidate("a", "Торговля", true),
                        new BindingCandidate("b", "Торговля (копия)", false)),
                    List.of("Торговля")),
                null)), ProjectIssuesSnapshot.EMPTY));
        inputs.put("41-session-without-git",
            SessionViewMapper.map(SessionSamples.withoutGit(Set.of()), ProjectIssuesSnapshot.EMPTY));
        FileIssues edited = Samples.file(Samples.ORDER, LiveState.COMPLETE, LiveMode.STANDALONE, false, 0,
            Samples.unverified(Samples.ORDER));
        inputs.put("42-session-without-git-edited", SessionViewMapper.map(
            SessionSamples.withoutGit(Set.of(Samples.ORDER)),
            Samples.snapshot(LayerStatus.NOT_LOADED, List.of(), List.of(edited))));
        return inputs;
    }
}
