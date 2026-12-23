/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.binding.BindingConfidence;
import ru.jimmo.edt.sonarq.core.binding.BindingEvidence;
import ru.jimmo.edt.sonarq.core.binding.BindingProposal;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.live.LiveFailure;
import ru.jimmo.edt.sonarq.core.localanalysis.CheckStage;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeChoice;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScope;
import ru.jimmo.edt.sonarq.core.serverdata.UnknownScopeReason;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;
import ru.jimmo.edt.sonarq.ui.issues.ChangesProblem;
import ru.jimmo.edt.sonarq.ui.issues.ConnectionStatus;
import ru.jimmo.edt.sonarq.ui.issues.ConnectionStatus.Kind;
import ru.jimmo.edt.sonarq.ui.issues.IssuesPresenter;
import ru.jimmo.edt.sonarq.ui.issues.LiveStatus;
import ru.jimmo.edt.sonarq.ui.issues.RefreshProgress;
import ru.jimmo.edt.sonarq.ui.issues.RussianTexts;
import ru.jimmo.edt.sonarq.ui.issues.Samples;
import ru.jimmo.edt.sonarq.ui.issues.ScopeOption;
import ru.jimmo.edt.sonarq.ui.issues.ViewChoices;
import ru.jimmo.edt.sonarq.ui.issues.ViewInput;
import ru.jimmo.edt.sonarq.ui.issues.ViewModel;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.ChangesState;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus;
import ru.jimmo.edt.sonarq.ui.session.ListState;
import ru.jimmo.edt.sonarq.ui.session.ScopeState;
import ru.jimmo.edt.sonarq.ui.session.SessionState;

/** Tests for {@link SessionViewMapper} and {@link FailureDetails}. */
public class SessionViewMapperTest
{
    private static final List<BindingCandidate> TWO =
        List.of(new BindingCandidate("a", "Trade A", true), new BindingCandidate("b", "Trade B", true));

    private RussianTexts russian;

    @Before
    public void setUp()
    {
        russian = new RussianTexts();
    }

    @After
    public void tearDown()
    {
        russian.close();
    }

    private static ViewInput map(SessionState state)
    {
        return SessionViewMapper.map(state, Samples.input().snapshot());
    }

    private static ConnectionStatus connection(BindingState binding)
    {
        return map(SessionSamples.bound(binding)).connection();
    }

    private static BindingState binding(BindingState.Kind kind, BindingProposal proposal, FailureKind failure)
    {
        return new BindingState(kind, null, proposal, failure);
    }

    @Test
    public void aWorkingSessionLooksLikeTheMockup()
    {
        ViewInput input = map(SessionSamples.good());
        ViewModel model = new IssuesPresenter(Samples.rules(), Samples.clock()).present(input, ViewChoices.DEFAULT);
        assertEquals("С сервера в 17:12, изменённые модули проверяются на лету", model.header().state());
        assertEquals("Merge request 147: Остатки по складам", model.header().scope());
        assertEquals(6, model.list().shown());
        assertNull(model.banner());
        assertNull(input.scopeNote());
    }

    @Test
    public void onlyACheckOnThisComputerIsAnnounced()
    {
        ProjectIssuesSnapshot issues = Samples.input().snapshot();
        assertNotNull(issues.baseline().loadedAt());
        assertEquals(issues.baseline().loadedAt(),
            SessionViewMapper.checkedAt(SessionSamples.withoutGit(Set.of()), issues));
        assertNull("it is the list of a server", SessionViewMapper.checkedAt(SessionSamples.good(), issues));
        assertNull("nothing was checked",
            SessionViewMapper.checkedAt(SessionSamples.withoutGit(Set.of()), ProjectIssuesSnapshot.EMPTY));
    }

    @Test
    public void everyStateOfTheBindingIsShown()
    {
        assertEquals(Kind.STARTING, connection(binding(BindingState.Kind.UNKNOWN, null, null)).kind());
        assertEquals(Kind.NOT_CONFIGURED, connection(binding(BindingState.Kind.NOT_CONFIGURED, null, null)).kind());
        assertEquals(Kind.SEARCHING, connection(binding(BindingState.Kind.SEARCHING, null, null)).kind());
        assertEquals("the search has not begun", Kind.STARTING,
            connection(binding(BindingState.Kind.NONE, null, null)).kind());
        assertEquals(Kind.WITHOUT_SERVER, connection(binding(BindingState.Kind.WITHOUT_SERVER, null, null)).kind());

        ConnectionStatus none = connection(binding(BindingState.Kind.NONE,
            BindingProposal.undecided(BindingConfidence.NONE, List.of(), List.of("trade", "Торговля")), null));
        assertEquals(Kind.NOT_BOUND, none.kind());
        assertEquals("На сервере нет проектов с именами: trade, Торговля", none.problem());
        assertEquals(Kind.UNREACHABLE,
            connection(binding(BindingState.Kind.NONE, null, FailureKind.TIMEOUT)).kind());

        ConnectionStatus several = connection(binding(BindingState.Kind.PROPOSED,
            BindingProposal.undecided(BindingConfidence.AMBIGUOUS, TWO, List.of("trade")), null));
        assertEquals(Kind.NOT_BOUND, several.kind());
        assertEquals("Нашлось несколько похожих проектов: Trade A, Trade B", several.problem());

        ConnectionStatus one = connection(binding(BindingState.Kind.PROPOSED,
            new BindingProposal(BindingConfidence.LIKELY, BindingEvidence.NAME, "a", "Trade A", null, TWO, List.of()),
            FailureKind.FORBIDDEN));
        assertEquals(Kind.PROPOSED, one.kind());
        assertEquals("Trade A", one.proposedProject());
        assertEquals(ServerFailureMessages.headline(FailureKind.FORBIDDEN, ""), one.problem());
    }

    @Test
    public void everyFailureOfTheServerHasATextWithoutPlaceholders()
    {
        Map<FailureKind, Kind> special = Map.of(FailureKind.UNKNOWN_HOST, Kind.UNREACHABLE,
            FailureKind.CONNECTION_REFUSED, Kind.UNREACHABLE, FailureKind.TIMEOUT, Kind.UNREACHABLE,
            FailureKind.NETWORK, Kind.UNREACHABLE, FailureKind.UNAUTHORIZED, Kind.DENIED, FailureKind.INVALID_TOKEN,
            Kind.DENIED, FailureKind.NOT_ANALYSED, Kind.NOT_ANALYSED, FailureKind.NOT_FOUND, Kind.MISSING);
        for (FailureKind failure : FailureKind.values())
        {
            // Behind a proxy that does not work the server cannot be reached.
            Kind expected = failure.name().startsWith("PROXY_") ? Kind.UNREACHABLE : Kind.FAILED;
            ConnectionStatus status = map(SessionSamples.state(SessionSamples.BOUND,
                SessionSamples.scopes(SessionSamples.SCOPE, null), SessionSamples.list(failure, ""),
                SessionSamples.READY)).connection();
            assertEquals(failure.name(), special.getOrDefault(failure, expected), status.kind());
            assertFalse(status.problem(), status.problem().isBlank() || status.problem().contains("{")
                || status.problem().contains("HTTP") || status.problem().contains(failure.name()));
        }
    }

    /** The search has found nothing, and the server does not know the key typed in instead either. */
    @Test
    public void aWrongKeyTypedInIsAMissingProject()
    {
        BindingProposal nothing =
            BindingProposal.undecided(BindingConfidence.NONE, List.of(), List.of("trade"));
        ConnectionStatus missing = connection(binding(BindingState.Kind.NONE, nothing, FailureKind.NOT_FOUND));
        assertEquals(Kind.MISSING, missing.kind());
        BindingProposal unsearched = BindingProposal.undecided(BindingConfidence.NONE, List.of(), List.of());
        assertEquals("the server was not asked before", Kind.FAILED,
            connection(binding(BindingState.Kind.NONE, unsearched, FailureKind.NOT_FOUND)).kind());
        assertEquals("the search itself was not answered: the address is wrong", Kind.FAILED,
            connection(binding(BindingState.Kind.NONE, null, FailureKind.NOT_FOUND)).kind());
    }

    /** With a wrong path in the address everything is "not found", and choosing a project is no way out. */
    @Test
    public void aWrongAddressIsNotAMissingProject()
    {
        ScopeState unknown = new ScopeState(null, List.of(), List.of(), List.of(), null,
            UnknownScopeReason.EDITION_UNKNOWN, FailureKind.NOT_FOUND);
        assertEquals(Kind.FAILED, map(SessionSamples.state(SessionSamples.BOUND, unknown,
            SessionSamples.list(FailureKind.NOT_FOUND, ""), SessionSamples.READY)).connection().kind());
        ScopeState refused = new ScopeState(null, List.of(), List.of(), List.of(), null,
            UnknownScopeReason.BRANCHES_UNAVAILABLE, FailureKind.NOT_FOUND);
        assertEquals(Kind.MISSING, map(SessionSamples.state(SessionSamples.BOUND, refused,
            SessionSamples.list(FailureKind.NOT_FOUND, ""), SessionSamples.READY)).connection().kind());
    }

    @Test
    public void aFailureOfTheScopeAndOfAnotherChoiceIsShown()
    {
        ScopeState refused = new ScopeState(SessionSamples.SCOPE, List.of(), List.of(), List.of(), null,
            UnknownScopeReason.MAIN_BRANCH_UNKNOWN, null);
        assertEquals("Сервер не сообщил, какие ветки есть у проекта", map(SessionSamples.state(SessionSamples.BOUND,
            refused, SessionSamples.list(null, ""), SessionSamples.READY)).connection().problem());

        BindingState kept = new BindingState(BindingState.Kind.BOUND, SessionSamples.BOUND.binding(), null,
            FailureKind.NOT_FOUND);
        ConnectionStatus status = map(SessionSamples.state(kept, SessionSamples.scopes(SessionSamples.SCOPE, null),
            SessionSamples.list(null, ""), SessionSamples.READY)).connection();
        assertEquals(Kind.CONNECTED, status.kind());
        assertEquals(ServerFailureMessages.headline(FailureKind.NOT_FOUND, ""), status.problem());
    }

    @Test
    public void theFailureOfAListOrOfASearchNamesItsOwnProxy()
    {
        ListState list = new ListState(ListState.Kind.STALE, null, FailureKind.PROXY_UNREACHABLE, "one.example.com:1",
            "", false, Set.of());
        assertTrue(map(SessionSamples.state(SessionSamples.BOUND, SessionSamples.scopes(SessionSamples.SCOPE, null),
            list, SessionSamples.READY)).connection().problem().contains("one.example.com:1"));
        assertTrue(connection(new BindingState(BindingState.Kind.NONE, null, null, FailureKind.PROXY_UNREACHABLE,
            "two.example.com:2")).problem().contains("two.example.com:2"));
    }

    @Test
    public void theCheckOfTheProjectExplainsItsFailureItself()
    {
        SessionState state = SessionSamples.state(binding(BindingState.Kind.WITHOUT_SERVER, null, null),
            SessionSamples.scopes(null, null), SessionSamples.list(FailureKind.OTHER, "Не хватило памяти\nat Main"),
            SessionSamples.READY);
        assertEquals("Не хватило памяти", map(state).connection().problem());
        String details = FailureDetails.server(state);
        assertTrue(details, details.contains("at Main") && !details.contains(SessionSamples.SERVER));
    }

    @Test
    public void theDetailsHaveNoCredentials()
    {
        SessionState bound = SessionSamples.state(SessionSamples.BOUND, SessionSamples.scopes(null, null),
            SessionSamples.list(FailureKind.URL_WITH_CREDENTIALS, "GET https://me:hidden-1@host/api, token=hidden-2"),
            SessionSamples.failed(EngineStatus.Problem.ENGINE, new LiveFailure(LiveFailure.Reason.CRASHED, 1, "")));
        SessionState state = new SessionState(bound.project(), "https://user:p@hidden-3/hidden-4@sonar.example.com",
            bound.binding(), bound.scope(), bound.list(), bound.changes(), new EngineStatus(EngineStatus.Kind.FAILED,
                null, EngineStatus.Problem.ENGINE, null, "Authorization: Bearer hidden-5", 0, 0), null);
        String server = FailureDetails.server(state);
        assertFalse(server, server.contains("hidden"));
        assertTrue(server, server.contains("sonar.example.com") && server.contains("host/api"));
        String live = FailureDetails.live(state);
        assertFalse(live, live.contains("hidden"));
    }

    // The branch

    @Test
    public void branchesAndMergeRequestsCanBeChosen()
    {
        ViewInput input = map(SessionSamples.good());
        assertEquals("the newest first", List.of("Merge request 148: feature",
            "Merge request 147: Остатки по складам", "Ветка main", "Ветка release"),
            input.scopes().stream().map(ScopeOption::label).toList());
        assertEquals(input.scope(), input.scopes().get(1));
        assertEquals(new ScopeChoice(ScopeChoice.Kind.MERGE_REQUEST, "147"),
            SessionViewMapper.choice(input.scope().id()));
        assertEquals(new ScopeChoice(ScopeChoice.Kind.BRANCH, "release"),
            SessionViewMapper.choice(input.scopes().getLast().id()));

        ViewInput chosen = map(SessionSamples.state(SessionSamples.BOUND,
            SessionSamples.scopes(SessionSamples.scope(null, ServerScope.Reason.BRANCH_CHOSEN, false),
                new ScopeChoice(ScopeChoice.Kind.BRANCH, "main")),
            SessionSamples.list(null, ""), SessionSamples.READY));
        assertEquals("Ветка main", chosen.scope().label());
        assertEquals("Выбирать автоматически", chosen.scopes().getFirst().label());
        assertNull(SessionViewMapper.choice(chosen.scopes().getFirst().id()));
    }

    @Test
    public void severalMergeRequestsOfTheBranchAskForAChoice()
    {
        ViewInput input = map(SessionSamples.state(SessionSamples.BOUND,
            SessionSamples.scopes(SessionSamples.scope(null, ServerScope.Reason.BRANCH_ANALYSED, false), null,
                SessionSamples.OTHER_REQUEST, SessionSamples.REQUEST),
            SessionSamples.list(null, ""), SessionSamples.READY));
        assertEquals("Выберите merge request.", input.notice().title());
        assertEquals(4, input.scopes().size());
    }

    @Test
    public void aProblemWithTheProjectComesBeforeTheChoiceOfAMergeRequest()
    {
        ScopeState scope = SessionSamples.scopes(
            SessionSamples.scope(null, ServerScope.Reason.BRANCH_ANALYSED, false), null,
            SessionSamples.OTHER_REQUEST, SessionSamples.REQUEST);
        for (FailureKind failure : List.of(FailureKind.NOT_FOUND, FailureKind.UNAUTHORIZED, FailureKind.NOT_ANALYSED))
        {
            assertNull(failure.name(), map(SessionSamples.state(SessionSamples.BOUND, scope,
                SessionSamples.list(failure, ""), SessionSamples.READY)).notice());
        }
        assertEquals("Выберите merge request.", map(SessionSamples.state(SessionSamples.BOUND, scope,
            SessionSamples.list(FailureKind.TIMEOUT, ""), SessionSamples.READY)).notice().title());
    }

    @Test
    public void anUnusualBranchIsExplained()
    {
        assertEquals("Сервер ещё не анализировал вашу ветку, поэтому показаны замечания ветки main",
            note(ServerScope.Reason.BRANCH_NOT_ANALYSED, false));
        assertTrue(note(ServerScope.Reason.NO_LOCAL_BRANCH, false).contains("main"));
        assertEquals("Выбранной ветки на сервере больше нет", note(ServerScope.Reason.BRANCH_ANALYSED, true));
        assertNull(note(ServerScope.Reason.BRANCH_ANALYSED, false));
    }

    private static String note(ServerScope.Reason reason, boolean dropped)
    {
        return map(SessionSamples.state(SessionSamples.BOUND,
            SessionSamples.scopes(SessionSamples.scope(null, reason, dropped), null), SessionSamples.list(null, ""),
            SessionSamples.READY)).scopeNote();
    }

    // The live analysis

    private static LiveStatus live(EngineStatus engine)
    {
        return map(SessionSamples.state(SessionSamples.BOUND, SessionSamples.scopes(SessionSamples.SCOPE, null),
            SessionSamples.list(null, ""), engine)).live();
    }

    @Test
    public void theReasonsOfASilentEngineAreToldApart()
    {
        assertEquals(LiveStatus.DISABLED, live(SessionSamples.off(EngineStatus.OffReason.DISABLED)));
        assertEquals(LiveStatus.OFF, live(SessionSamples.off(EngineStatus.OffReason.NOT_BOUND)));
        assertEquals("it starts with the first change", LiveStatus.READY,
            live(SessionSamples.off(EngineStatus.OffReason.NO_CHANGES)));
        LiveStatus other = live(SessionSamples.off(EngineStatus.OffReason.OTHER_PROJECT));
        assertEquals(LiveStatus.Kind.OFF, other.kind());
        assertTrue(other.note(), other.note().startsWith("Сейчас на лету проверяется другой проект"));
    }

    @Test
    public void theDownloadAndARestartAreExplained()
    {
        assertEquals("Скачиваем движок: скачано 45 из 170 МБ", live(new EngineStatus(EngineStatus.Kind.INSTALLING,
            null, null, null, "", 45_300_000, 170_000_000)).note());
        assertEquals("Скачиваем движок, около 170 МБ",
            live(new EngineStatus(EngineStatus.Kind.INSTALLING, null, null, null, "", 0, 0)).note());
        LiveStatus restarting = live(new EngineStatus(EngineStatus.Kind.PREPARING, null, null,
            new LiveFailure(LiveFailure.Reason.CRASHED, 1, ""), "", 0, 0));
        assertEquals("Движок перезапускается. Движок неожиданно завершился", restarting.note());
        assertEquals(LiveStatus.PREPARING,
            live(new EngineStatus(EngineStatus.Kind.PREPARING, null, null, null, "", 0, 0)));
    }

    @Test
    public void everyFailureOfTheEngineHasItsOwnText()
    {
        Set<String> texts = new HashSet<>();
        for (EngineStatus.Problem problem : EngineStatus.Problem.values())
        {
            LiveStatus status = live(SessionSamples.failed(problem, null));
            assertEquals(LiveStatus.Kind.FAILED, status.kind());
            assertEquals(problem == EngineStatus.Problem.ENGINE_FILE, status.causedBySettings());
            texts.add(status.note());
        }
        assertEquals(EngineStatus.Problem.values().length, texts.size());
        for (LiveFailure.Reason reason : LiveFailure.Reason.values())
        {
            String text = live(SessionSamples.failed(EngineStatus.Problem.ENGINE, new LiveFailure(reason, 3, "")))
                .note();
            assertFalse(text, text.isBlank() || text.contains(reason.name()));
        }
        String details = FailureDetails.live(SessionSamples.state(SessionSamples.BOUND,
            SessionSamples.scopes(null, null), SessionSamples.list(null, ""), SessionSamples.failed(
                EngineStatus.Problem.ENGINE, new LiveFailure(LiveFailure.Reason.OUT_OF_MEMORY, 3, "heap"))));
        assertTrue(details, details.contains("OUT_OF_MEMORY") && details.contains("disk"));
    }

    @Test
    public void localRulesInPlaceOfThoseOfTheServerAreNamed()
    {
        LiveStatus status =
            live(new EngineStatus(EngineStatus.Kind.READY, null, null, null, "", 0, 0, true));
        assertEquals(LiveStatus.Kind.READY, status.kind());
        assertEquals("Правила с сервера не загружены, проверяем по локальным настройкам", status.note());
    }

    @Test
    public void leftOutModulesAreCounted()
    {
        SessionState good = SessionSamples.good();
        ViewInput input = map(new SessionState(good.project(), good.serverUrl(), good.binding(), good.scope(),
            good.list(), SessionSamples.changes(350, 200), good.engine(), null));
        assertEquals("Проверяем на лету первые 200 изменённых модулей из 350", input.live().note());
        assertNull(input.openFile());
    }

    @Test
    public void changedModulesAreToldByWhetherTheyAreAnalysed()
    {
        SessionState good = SessionSamples.good();
        ChangesState changes = new ChangesState(true, null, ChangeScope.of(Set.of(Samples.ORDERS, Samples.ORDER)),
            Set.of(), 2, 1, Set.of(Samples.ORDERS), Set.of(Samples.ORDER));
        ViewInput input = map(new SessionState(good.project(), good.serverUrl(), good.binding(), good.scope(),
            good.list(), changes, good.engine(), null));
        assertEquals(Set.of(Samples.ORDERS), input.chosen());
        assertEquals(Set.of(Samples.ORDER), input.skipped());
    }

    // Changes and progress

    @Test
    public void unknownChangesHaveAReason()
    {
        SessionState good = SessionSamples.good();
        assertEquals(ChangesProblem.CALCULATING, changes(good, false, null));
        for (LocalChanges.Problem problem : LocalChanges.Problem.values())
        {
            assertEquals(ChangesProblem.of(problem), changes(good, true, problem));
        }
    }

    private static ChangesProblem changes(SessionState state, boolean calculated, LocalChanges.Problem problem)
    {
        ChangesState changes = new ChangesState(calculated, problem, ChangeScope.unknown(), Set.of(), 0, 0,
            Set.of(), Set.of());
        ViewInput input = map(new SessionState(state.project(), state.serverUrl(), state.binding(), state.scope(),
            state.list(), changes, state.engine(), null));
        assertFalse(input.changes().known());
        return input.changesProblem();
    }

    @Test
    public void withoutGitTheModulesOfThisSessionAreShown()
    {
        ViewInput input = map(SessionSamples.withoutGit(Set.of(Samples.ORDERS)));
        assertEquals(Set.of(Samples.ORDERS), input.changes().paths());
        assertEquals(ChangesProblem.NO_GIT, input.changesProblem());
        ViewModel model = new IssuesPresenter(Samples.rules(), Samples.clock()).present(input, ViewChoices.DEFAULT);
        assertEquals(4, model.list().shown());
        assertTrue(model.status(), model.status().endsWith("Проекта нет в git, сравнить модули не с чем. "
            + "Показаны только модули, изменённые в этом сеансе."));
        assertFalse(map(SessionSamples.withoutGit(Set.of())).changes().known());
    }

    @Test
    public void mergeRequestsAreOrderedByNumberNotByText()
    {
        ScopeState good = SessionSamples.good().scope();
        List<MergeRequestInfo> requests = Stream.of("9", "x", "100", "20").map(SessionSamples::request).toList();
        ScopeState scope = new ScopeState(good.scope(), good.branches(), requests, requests.subList(3, 4), null, null,
            null);
        assertEquals(List.of("20", "100", "9", "x"), map(SessionSamples.state(SessionSamples.BOUND, scope,
            SessionSamples.list(null, ""), SessionSamples.READY)).scopes().stream().map(ScopeOption::mergeRequest)
                .filter(Objects::nonNull).toList());
    }

    @Test
    public void aStoppedCheckIsShownAsSuch()
    {
        ListState stopping = new ListState(ListState.Kind.LOADED, new ListState.Progress(0, 0), null, "", "", true,
            Set.of(Samples.ORDER));
        ViewInput input = map(SessionSamples.state(binding(BindingState.Kind.WITHOUT_SERVER, null, null),
            SessionSamples.scopes(null, null), stopping, SessionSamples.READY));
        assertEquals(RefreshProgress.STOPPING, input.progress());
        assertEquals(Set.of(Samples.ORDER), input.uncovered());
        ViewModel model = new IssuesPresenter(Samples.rules(), Samples.clock()).present(input, ViewChoices.DEFAULT);
        assertEquals("Останавливаем проверку", model.header().state());
        assertTrue("the button does nothing", model.header().stopping());
        ViewModel empty = new IssuesPresenter(Samples.rules(), Samples.clock())
            .present(input.withSnapshot(null), ViewChoices.DEFAULT);
        assertEquals("Останавливаем проверку", empty.page().title());
        assertEquals(List.of(), empty.page().actions());
    }

    @Test
    public void aCheckThatWaitsForTheEngineShowsTheDownload()
    {
        ListState installing = new ListState(ListState.Kind.EMPTY, new ListState.Progress(0, 0, true, null), null, "");
        ViewInput input = map(SessionSamples.state(binding(BindingState.Kind.WITHOUT_SERVER, null, null),
            SessionSamples.scopes(null, null), installing, SessionSamples.READY));
        IssuesPresenter presenter = new IssuesPresenter(Samples.rules(), Samples.clock());
        ViewModel empty = presenter.present(input.withSnapshot(null), ViewChoices.DEFAULT);
        assertEquals("Проверяем весь проект", empty.page().title());
        assertEquals(List.of("Скачиваем движок, около 170 МБ."), empty.page().lines());
        assertEquals("Скачиваем движок, около 170 МБ",
            presenter.present(input, ViewChoices.DEFAULT).header().state());

        EngineStatus live =
            new EngineStatus(EngineStatus.Kind.INSTALLING, null, null, null, "", 45_300_000, 170_000_000);
        assertEquals("Скачиваем движок: скачано 45 из 170 МБ",
            map(SessionSamples.state(binding(BindingState.Kind.WITHOUT_SERVER, null, null),
                SessionSamples.scopes(null, null), installing, live)).progress().note());
    }

    @Test
    public void theProgressOfTheListIsPassedOn()
    {
        ListState loading =
            new ListState(ListState.Kind.CACHED, new ListState.Progress(2100, 4560), FailureKind.TIMEOUT, "");
        ViewInput input = map(SessionSamples.state(SessionSamples.BOUND,
            SessionSamples.scopes(SessionSamples.SCOPE, null), loading, SessionSamples.READY));
        assertEquals(new RefreshProgress(2100, 4560), input.progress());
        assertNull(map(SessionSamples.good()).progress());
    }

    @Test
    public void theStageOfTheCheckIsPassedOn()
    {
        CheckStage stage = CheckStage.analyzing(5);
        ListState checking = new ListState(ListState.Kind.LOADED,
            new ListState.Progress(665, 2184, false, null, stage), null, "");
        assertEquals(new RefreshProgress(665, 2184, false, null, null, stage),
            map(SessionSamples.state(binding(BindingState.Kind.WITHOUT_SERVER, null, null),
                SessionSamples.scopes(null, null), checking, SessionSamples.READY)).progress());
    }

    @Test
    public void theScopeBeingLoadedIsPassedOn()
    {
        assertEquals("release", loading(ScopeChoice.Kind.BRANCH, "release").name());
        assertEquals("113", loading(ScopeChoice.Kind.MERGE_REQUEST, "113").mergeRequest());
    }

    private static ScopeOption loading(ScopeChoice.Kind kind, String value)
    {
        ListState list = new ListState(ListState.Kind.LOADED,
            new ListState.Progress(0, 0, false, new ScopeChoice(kind, value)), null, "");
        return map(SessionSamples.state(SessionSamples.BOUND, SessionSamples.scopes(SessionSamples.SCOPE, null), list,
            SessionSamples.READY)).progress().scope();
    }
}
