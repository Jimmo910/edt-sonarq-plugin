/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.binding.BindingConfidence;
import ru.jimmo.edt.sonarq.core.binding.BindingEvidence;
import ru.jimmo.edt.sonarq.core.binding.BindingProposal;
import ru.jimmo.edt.sonarq.core.binding.PrefixCheck;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeChoice;
import ru.jimmo.edt.sonarq.core.serverdata.UnknownScopeReason;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus.OffReason;
import ru.jimmo.edt.sonarq.ui.session.FakeSonar.Issue;
import ru.jimmo.edt.sonarq.ui.session.FakeSonar.MergeRequest;
import ru.jimmo.edt.sonarq.ui.settings.BindingResolution;

/** Tests for the binding, the start and the refresh of a {@link ProjectSession}. */
public class ProjectSessionServerTest
{
    private static final String SEARCH = "/api/issues/search";

    private static final long RETRY = 60_000;

    private SessionKit kit;

    @Before
    public void setUp() throws Exception
    {
        kit = new SessionKit();
    }

    @After
    public void tearDown()
    {
        kit.close();
    }

    @Test
    public void loadsTheListOfTheServer()
    {
        List<ListState> states = new ArrayList<>();
        kit.session.addListener((state, issues) -> states.add(state.list()));
        kit.activate();
        // In one thread the first load is over before the issues of the new binding arrive and a state is published.
        kit.session.refresh();
        kit.scheduler.run();

        SessionState state = kit.session.state();
        assertEquals(BindingState.Kind.BOUND, state.binding().kind());
        assertEquals(ListState.Kind.LOADED, state.list().kind());
        assertEquals("main", state.scope().scope().branch());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
        assertTrue("the progress is told", states.stream().anyMatch(ListState::isLoading));
        assertFalse(state.list().isLoading());
        assertTrue(state.changes().calculated());
        assertEquals("nothing is changed", 0, state.changes().modules());
        assertEquals(OffReason.NO_CHANGES, state.engine().offReason());
        assertEquals("nothing to analyse, so nothing is installed", 0, kit.engines.installations);
    }

    @Test
    public void aPassiveSessionShowsTheCachedListWithoutAskingTheServer()
    {
        kit.activate();
        kit.end();
        int before = kit.sonar.http.requests().size();
        kit.create(kit.scheduler, ChangedModules.LIMIT);

        kit.session.start();
        kit.scheduler.run();

        assertEquals(ListState.Kind.CACHED, kit.session.state().list().kind());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
        assertEquals(before, kit.sonar.http.requests().size());
        assertFalse("git is left alone", kit.session.state().changes().calculated());

        kit.sonar.put("main", new Issue("new", SessionKit.A, 2));
        kit.activate();
        assertEquals("the refresh replaces the cache", ListState.Kind.LOADED, kit.session.state().list().kind());
        assertEquals(List.of("new@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void startsOfflineWithTheCacheAndTriesAgainWithPauses()
    {
        kit.activate();
        kit.end();
        kit.sonar.statuses.put("*", 500);
        kit.create(kit.scheduler, ChangedModules.LIMIT);
        kit.activate();

        SessionState state = kit.session.state();
        assertEquals(ListState.Kind.STALE, state.list().kind());
        assertEquals(FailureKind.SERVER_ERROR, state.list().failure());
        assertEquals(UnknownScopeReason.EDITION_UNKNOWN, state.scope().problem());
        assertEquals("the scope of the last time stays", "main", state.scope().scope().branch());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
        assertTrue(kit.session.issues().baseline().stale());
        assertTrue("the changes are known without the server", state.changes().calculated());

        long asked = attempts();
        kit.scheduler.advance(RETRY - 1);
        assertEquals(asked, attempts());
        kit.scheduler.advance(1);
        assertEquals(asked + 1, attempts());
        kit.scheduler.advance(RETRY);
        assertEquals("the pause grows", asked + 1, attempts());

        kit.sonar.statuses.clear();
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals("a request of the user does not wait", ListState.Kind.LOADED,
            kit.session.state().list().kind());
        assertFalse(kit.session.issues().baseline().stale());
    }

    private long attempts()
    {
        return kit.sonar.requests("/api/navigation/global");
    }

    @Test
    public void aRefusedTokenIsNotTriedAgain()
    {
        kit.sonar.statuses.put("*", 401);
        kit.activate();
        assertEquals(FailureKind.UNAUTHORIZED, kit.session.state().list().failure());
        long asked = attempts();
        kit.scheduler.advance(24 * 60 * RETRY);
        assertEquals(asked, attempts());
    }

    private void changeSettings()
    {
        kit.session.settingsChanged();
        kit.scheduler.run();
    }

    @Test
    public void aCorrectedTokenLoadsTheListAtOnce()
    {
        kit.sonar.statuses.put("*", 401);
        kit.activate();
        assertEquals(FailureKind.UNAUTHORIZED, kit.session.state().list().failure());

        kit.sonar.statuses.clear();
        kit.host.token = "new-token";
        changeSettings();
        assertEquals(ListState.Kind.LOADED, kit.session.state().list().kind());
        assertNull(kit.session.state().list().failure());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
    }

    /** The certificate file, for example, may have been replaced by another one with the same name. */
    @Test
    public void afterAFailureAnyChangeOfTheSettingsEndsThePause()
    {
        kit.sonar.statuses.put("*", 500);
        kit.activate();
        kit.sonar.statuses.clear();
        long asked = attempts();
        changeSettings();
        assertEquals(asked + 1, attempts());
        assertEquals(ListState.Kind.LOADED, kit.session.state().list().kind());
        kit.scheduler.advance(10 * RETRY);
        assertEquals("the planned repetition is dropped", asked + 1, attempts());
    }

    @Test
    public void aGoodListIsLoadedAgainOnlyForAnotherToken()
    {
        kit.activate();
        long loads = kit.sonar.requests(SEARCH);
        changeSettings();
        assertEquals("nothing that matters has changed", loads, kit.sonar.requests(SEARCH));
        kit.host.token = "new-token";
        changeSettings();
        assertEquals(loads + 1, kit.sonar.requests(SEARCH));
        changeSettings();
        assertEquals(loads + 1, kit.sonar.requests(SEARCH));
    }

    /** The settings page stores the address before the token, so a load may have begun in between. */
    @Test
    public void aLoadWithTheOldTokenGivesWayToOneWithTheNew()
    {
        kit.host.afterToken.set(() ->
        {
            kit.host.token = "new-token";
            changeSettings();
        });
        kit.activate();
        assertEquals(ListState.Kind.LOADED, kit.session.state().list().kind());
        String last = kit.sonar.http.authHeaders().getLast();
        assertTrue(last, last.contains("new-token"));
    }

    @Test
    public void aPassiveSessionDoesNotAskTheServerForANewToken()
    {
        kit.session.start();
        kit.scheduler.run();
        kit.host.token = "new-token";
        changeSettings();
        assertEquals(List.of(), kit.sonar.http.requests());
    }

    @Test
    public void anotherTokenMayFindOtherProjects()
    {
        propose();
        kit.activate();
        assertEquals(1, kit.host.searches);
        changeSettings();
        assertEquals(1, kit.host.searches);
        kit.host.token = "new-token";
        changeSettings();
        assertEquals(2, kit.host.searches);
    }

    @Test
    public void refreshesByTheTimerOfTheSettings()
    {
        kit.host.setRefresh(15 * RETRY);
        kit.activate();
        long loads = kit.sonar.requests(SEARCH);
        kit.scheduler.advance(15 * RETRY);
        assertEquals(loads + 1, kit.sonar.requests(SEARCH));
        kit.scheduler.advance(15 * RETRY);
        assertEquals(loads + 2, kit.sonar.requests(SEARCH));

        kit.host.setRefresh(0);
        kit.session.settingsChanged();
        kit.scheduler.advance(60 * RETRY);
        assertEquals(loads + 2, kit.sonar.requests(SEARCH));
    }

    @Test
    public void aSecondRequestJoinsTheRunningLoad()
    {
        kit.activate();
        long loads = kit.sonar.requests(SEARCH);
        kit.session.refresh();
        kit.session.refresh();
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals(loads + 1, kit.sonar.requests(SEARCH));
    }

    @Test
    public void anotherBranchBringsItsListAndDropsLocalState() throws Exception
    {
        kit.sonar.branches.add("other");
        kit.sonar.put("other", new Issue("o3", SessionKit.A, 3));
        kit.activate();
        kit.save(SessionKit.B, "changed\n");
        kit.scan();
        assertEquals(1, kit.session.state().changes().modules());

        kit.repository.write(SessionKit.B, SessionKit.TEXT);
        kit.repository.branch("other");
        kit.session.headMayHaveChanged();
        kit.scheduler.advance(ProjectSession.HEAD_PAUSE);

        assertEquals("other", kit.session.state().scope().scope().branch());
        assertEquals(List.of("o3@3"), kit.shown(SessionKit.A));
        assertEquals(List.of(), kit.shown(SessionKit.B));
        assertEquals(0, kit.session.state().changes().modules());
        assertEquals(ListState.Kind.LOADED, kit.session.state().list().kind());
    }

    @Test
    public void aCommitOnlyLooksForChangesAgain() throws Exception
    {
        kit.activate();
        kit.save(SessionKit.A, "MARK();\n");
        kit.scan();
        long loads = kit.sonar.requests(SEARCH);
        int engines = kit.engines.engines.size();

        kit.repository.commit();
        kit.session.headMayHaveChanged();
        kit.scheduler.advance(ProjectSession.HEAD_PAUSE);

        assertEquals("the list may have changed too", loads + 1, kit.sonar.requests(SEARCH));
        assertEquals("the module differs from the base still", 1, kit.session.state().changes().modules());
        assertEquals("the results stay", engines, kit.engines.engines.size());
        assertFalse(kit.file(SessionKit.A).stale());
    }

    @Test
    public void theMergeRequestOfTheBranchIsAdded()
    {
        kit.sonar.mergeRequests.add(new MergeRequest("7", "feature", "main"));
        kit.sonar.put("!7", new Issue("mr", SessionKit.C, 2));
        kit.activate();

        assertEquals("7", kit.session.state().scope().scope().mergeRequest().key());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
        assertEquals(List.of("mr@2"), kit.shown(SessionKit.C));

        kit.sonar.mergeRequests.clear();
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals("a closed one disappears", List.of(), kit.shown(SessionKit.C));
    }

    @Test
    public void theUserChoosesBetweenSeveralMergeRequests()
    {
        kit.sonar.branches.add("next");
        kit.sonar.mergeRequests.add(new MergeRequest("7", "feature", "main"));
        kit.sonar.mergeRequests.add(new MergeRequest("8", "feature", "next"));
        kit.sonar.put("!8", new Issue("mr", SessionKit.C, 2));
        kit.activate();
        assertEquals(2, kit.session.state().scope().candidates().size());
        assertNull(kit.session.state().scope().scope().mergeRequest());

        kit.session.chooseScope(kit.session.state().serverProject(),
            new ScopeChoice(ScopeChoice.Kind.MERGE_REQUEST, "8"));
        kit.scheduler.run();

        assertEquals("next", kit.session.state().scope().scope().branch());
        assertEquals(List.of("mr@2"), kit.shown(SessionKit.C));
        assertTrue(kit.session.state().scope().candidates().isEmpty());
    }

    /** Lets the user choose the branch "next", whose only issue is "n3", and records what is published on the way. */
    private List<String> chooseNext()
    {
        kit.sonar.branches.add("next");
        kit.sonar.put("next", new Issue("n3", SessionKit.A, 3));
        kit.activate();
        List<String> published = new ArrayList<>();
        kit.session.addListener((state, issues) -> published.add(state.scope().scope().branch() + ' '
            + issues.files().get(SessionKit.A).issues().getFirst().id().value()));
        kit.session.chooseScope(kit.session.state().serverProject(),
            new ScopeChoice(ScopeChoice.Kind.BRANCH, "next"));
        return published;
    }

    @Test
    public void theBranchAndItsIssuesAreShownTogether()
    {
        List<String> published = chooseNext();
        kit.scheduler.run();
        assertEquals(List.of("next n3"),
            published.stream().distinct().filter(text -> !text.equals("main a2")).toList());
        assertEquals("next n3", published.getLast());
        assertEquals("next", kit.session.state().scope().choice().value());
    }

    @Test
    public void theLoadingOfAnotherBranchNamesIt()
    {
        chooseNext();
        List<ScopeChoice> loading = new ArrayList<>();
        kit.session.addListener((state, issues) ->
        {
            if (state.list().isLoading())
            {
                loading.add(state.list().progress().scope());
            }
        });
        kit.scheduler.run();
        assertEquals(List.of(new ScopeChoice(ScopeChoice.Kind.BRANCH, "next")), loading.stream().distinct().toList());

        loading.clear();
        kit.session.refresh();
        kit.scheduler.run();
        assertFalse(loading.isEmpty());
        assertTrue("a refresh of the shown branch", loading.stream().allMatch(Objects::isNull));
    }

    @Test
    public void aChosenBranchThatIsGoneIsNotNamedAnyLonger()
    {
        chooseNext();
        kit.sonar.branches.remove("next");
        // What the answer about the branches has changed is published before the issues come.
        kit.sonar.beforeIssues = kit.scheduler::run;
        List<ScopeChoice> loading = new ArrayList<>();
        kit.session.addListener((state, issues) ->
        {
            if (state.list().isLoading() && state.scope().choice() != null)
            {
                loading.add(state.list().progress().scope());
            }
        });
        kit.scheduler.run();
        assertFalse(loading.isEmpty());
        assertTrue(loading.stream().allMatch(Objects::isNull));
    }

    @Test
    public void aCancelledChangeOfTheBranchLeavesTheEarlierOneWithItsList()
    {
        chooseNext();
        kit.sonar.beforeIssues = kit.session::cancelRefresh;
        kit.scheduler.run();
        SessionState state = kit.session.state();
        assertEquals("main", state.scope().scope().branch());
        assertNull(state.scope().choice());
        assertFalse(state.list().isLoading());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));

        kit.sonar.beforeIssues = () ->
        {
        };
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals("a refresh does not bring back the cancelled choice", "main",
            kit.session.state().scope().scope().branch());
    }

    @Test
    public void aBranchThatCannotBeLoadedDoesNotReplaceTheShownOne()
    {
        chooseNext();
        kit.sonar.statuses.put(SEARCH, 500);
        kit.scheduler.run();
        assertEquals("main", kit.session.state().scope().scope().branch());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
        assertEquals(FailureKind.SERVER_ERROR, kit.session.state().list().failure());
    }

    /** On a server without branches nothing but the empty list is left of a deleted project. */
    @Test
    public void aMissingProjectDoesNotReplaceAGoodList()
    {
        kit.sonar.edition = "community";
        kit.sonar.statuses.put("/api/project_pull_requests/list", 404);
        kit.activate();
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));

        kit.sonar.put("main");
        for (String path : List.of("project_branches/list", "project_analyses/search", "hotspots/search",
            "components/show"))
        {
            kit.sonar.statuses.put("/api/" + path, 404);
        }
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals(FailureKind.NOT_FOUND, kit.session.state().list().failure());
        assertEquals(ListState.Kind.STALE, kit.session.state().list().kind());
        assertEquals("in memory", List.of("a2@2"), kit.shown(SessionKit.A));

        kit.end();
        kit.create(kit.scheduler, ChangedModules.LIMIT);
        kit.session.start();
        kit.scheduler.run();
        assertEquals("in the cache", List.of("a2@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void aProjectIsCleanOnlyAfterAnAnalysis()
    {
        kit.sonar.put("main");
        kit.sonar.analyses.put("main", "");
        kit.activate();
        assertEquals(FailureKind.NOT_ANALYSED, kit.session.state().list().failure());
        assertFalse(kit.session.issues().baseline().isLoaded());

        kit.sonar.analyses.put("main", "A1");
        kit.session.refresh();
        kit.scheduler.run();
        assertNull(kit.session.state().list().failure());
        assertTrue(kit.session.issues().baseline().isLoaded());
        assertEquals(0, kit.session.issues().baseline().loaded());
    }

    /** Both fail in the same way, so the kind alone does not tell which request the details are about. */
    @Test
    public void eachSessionKeepsTheDetailsOfItsOwnFailure() throws Exception
    {
        try (SessionKit other = new SessionKit("other-project", kit))
        {
            kit.sonar.beforeIssues = ProjectSessionServerTest::dropConnection;
            other.sonar.beforeBranches = ProjectSessionServerTest::dropConnection;
            kit.session.activate();
            other.session.activate();
            kit.scheduler.run();

            ListState issues = kit.session.state().list();
            ListState branches = other.session.state().list();
            assertEquals(FailureKind.NETWORK, issues.failure());
            assertEquals(FailureKind.NETWORK, branches.failure());
            assertTrue(issues.detail(), issues.detail().contains(kit.sonar.http.url() + SEARCH));
            assertTrue(branches.detail(),
                branches.detail().contains(other.sonar.http.url() + "/api/project_branches/list"));
        }
    }

    /** The test server closes the connection without an answer. */
    private static void dropConnection()
    {
        throw new IllegalStateException("no answer");
    }

    @Test
    public void withDeniedCapabilitiesTheLastListStaysAndLiveAnalysisGoesOn() throws Exception
    {
        kit.activate();
        kit.sonar.statuses.put("/api/project_branches/list", 403);
        kit.session.refresh();
        kit.scheduler.run();

        SessionState state = kit.session.state();
        assertEquals(UnknownScopeReason.BRANCHES_UNAVAILABLE, state.scope().problem());
        assertEquals(FailureKind.FORBIDDEN, state.list().failure());
        assertEquals(ListState.Kind.STALE, state.list().kind());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));

        kit.save(SessionKit.A, SessionKit.TEXT + "MARK(2);\n");
        kit.scan();
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
    }

    @Test
    public void aSureBindingIsUsedWithoutQuestions()
    {
        kit.unbound();
        kit.host.found = new BindingResolution(BindingResolution.Source.FOUND,
            new ProjectBinding(FakeSonar.KEY, "", ""), null);
        kit.activate();
        assertEquals(BindingState.Kind.BOUND, kit.session.state().binding().kind());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));

        // The binding was not stored, as when its prefix cannot be verified yet.
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals("it is not searched for again", 1, kit.host.searches);
        assertEquals(BindingState.Kind.BOUND, kit.session.state().binding().kind());
    }

    @Test
    public void aProposalWaitsForTheUser() throws Exception
    {
        propose();
        kit.activate();
        BindingState binding = kit.session.state().binding();
        assertEquals(BindingState.Kind.PROPOSED, binding.kind());
        assertEquals(FakeSonar.KEY, binding.proposal().projectKey());
        kit.save(SessionKit.A, "MARK();\n");
        kit.scan();
        assertEquals("the list is not loaded", 0, kit.sonar.requests(SEARCH));
        assertEquals("nothing is downloaded", 0, kit.engines.installations);
        assertEquals(OffReason.NOT_BOUND, kit.session.state().engine().offReason());

        kit.session.confirmBinding(kit.session.state());
        kit.scheduler.run();
        assertEquals(BindingState.Kind.BOUND, kit.session.state().binding().kind());
        assertEquals(FakeSonar.KEY, kit.host.binding.projectKey());
        assertEquals(ListState.Kind.LOADED, kit.session.state().list().kind());
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
    }

    private void propose()
    {
        kit.unbound();
        BindingProposal proposal = new BindingProposal(BindingConfidence.LIKELY, BindingEvidence.NAME, FakeSonar.KEY,
            "Trade", new PrefixCheck(PrefixCheck.Outcome.PASSED, "", 3, 3),
            List.of(new BindingCandidate(FakeSonar.KEY, "Trade", true)), List.of("trade"));
        kit.host.found = new BindingResolution(BindingResolution.Source.UNRESOLVED, kit.host.binding, proposal);
    }

    @Test
    public void theUserMayChooseAnotherProject()
    {
        propose();
        kit.activate();
        kit.session.chooseBinding(kit.sonar.http.url(), "other-key");
        kit.scheduler.run();
        assertEquals("other-key", kit.session.state().binding().binding().projectKey());
    }

    /** The session hears of the new address a little later; what was found there is not a project of the old server. */
    @Test
    public void aSearchDoesNotAskAnotherServer()
    {
        kit.unbound();
        kit.host.found = new BindingResolution(BindingResolution.Source.FOUND,
            new ProjectBinding(FakeSonar.KEY, "", ""), null);
        kit.host.afterSettings.set(() -> kit.host.setServerUrl("http://127.0.0.1:9"));
        kit.activate();
        assertEquals(0, kit.host.searches);
        assertNull(kit.session.state().serverProject());

        kit.session.settingsChanged();
        kit.scheduler.run();
        assertEquals(1, kit.host.searches);
        assertEquals("http://127.0.0.1:9", kit.session.state().serverProject().serverUrl());
    }

    @Test
    public void whatWasChosenForAnotherServerOrProjectIsNotUsed()
    {
        propose();
        kit.activate();
        SessionState shown = kit.session.state();
        kit.session.chooseBinding("http://127.0.0.1:9", "other-key");
        kit.scheduler.run();
        assertEquals(BindingState.Kind.PROPOSED, kit.session.state().binding().kind());

        kit.host.setServerUrl("http://127.0.0.1:9");
        kit.session.settingsChanged();
        kit.scheduler.run();
        kit.session.confirmBinding(shown);
        kit.scheduler.run();
        assertEquals("the same proposal of another server", BindingState.Kind.PROPOSED,
            kit.session.state().binding().kind());
    }

    @Test
    public void aBranchOfAnotherProjectIsNotChosen()
    {
        kit.sonar.branches.add("next");
        kit.activate();
        ServerProject shown = kit.session.state().serverProject();
        kit.host.binding = new ProjectBinding("another", "", "");
        kit.session.settingsChanged();
        kit.session.chooseScope(shown, new ScopeChoice(ScopeChoice.Kind.BRANCH, "next"));
        kit.scheduler.run();
        assertEquals("another", kit.session.state().serverProject().binding().projectKey());
        kit.session.chooseScope(shown, new ScopeChoice(ScopeChoice.Kind.BRANCH, "next"));
        kit.scheduler.run();
        assertNull(kit.session.state().scope().choice());
        assertEquals("main", kit.session.state().scope().scope().branch());
    }

    @Test
    public void withoutAnAddressNothingIsAsked()
    {
        kit.unbound();
        kit.host.setServerUrl(null);
        kit.activate();
        assertEquals(BindingState.Kind.NOT_CONFIGURED, kit.session.state().binding().kind());
        assertEquals(0, kit.host.searches);
        assertTrue(kit.sonar.http.requests().isEmpty());
    }

    @Test
    public void worksWithoutAServerWhenTheUserWantsIt() throws Exception
    {
        propose();
        kit.activate();
        kit.save(SessionKit.A, SessionKit.TEXT + "MARK(2);\n");
        kit.scan();

        kit.session.workWithoutServer(true);
        kit.scheduler.run();

        SessionState state = kit.session.state();
        assertEquals(BindingState.Kind.WITHOUT_SERVER, state.binding().kind());
        assertEquals(EngineStatus.Kind.READY, state.engine().kind());
        assertEquals("there is nothing to compare with", List.of("live@2", "live@4"), kit.shown(SessionKit.A));
        assertEquals(0, kit.sonar.requests(SEARCH));

        kit.session.workWithoutServer(false);
        kit.scheduler.run();
        assertEquals(BindingState.Kind.PROPOSED, kit.session.state().binding().kind());
        assertEquals(0, kit.engines.running());
    }

    @Test
    public void anotherBindingStartsFromTheBeginning()
    {
        kit.activate();
        kit.host.binding = new ProjectBinding("another", "", "");
        kit.session.settingsChanged();
        kit.scheduler.run();
        assertEquals("another", kit.session.state().binding().binding().projectKey());
        assertNull("the issues of the other project are gone", kit.file(SessionKit.A));
        assertNotNull(kit.session.state().scope().scope());
    }

    @Test
    public void theOpenFileIsPartOfTheState()
    {
        kit.activate();
        kit.session.editorChanged(SessionKit.A, SessionKit.TEXT, false);
        kit.session.editorActivated(SessionKit.A);
        kit.scheduler.run();
        assertEquals(SessionKit.A, kit.session.state().openFile());
        kit.session.editorClosed(SessionKit.A);
        kit.scheduler.run();
        assertNull(kit.session.state().openFile());
    }

    @Test
    public void withoutAServerTheOldOneIsNotAskedAnyMore() throws Exception
    {
        kit.activate();
        kit.save(SessionKit.A, "MARK();\n");
        kit.session.workWithoutServer(true);
        kit.scheduler.run();
        assertNothingIsAsked();
        assertEquals("nothing is compared", List.of("live@1", "live@2"), kit.shown(SessionKit.B));
    }

    /** Does what needs lists and analysed texts, and lets a day pass. */
    private void assertNothingIsAsked() throws Exception
    {
        List<String> requests = kit.sonar.http.requests();
        int before = requests.size();
        kit.save(SessionKit.B, "MARK();\nMARK();\n");
        kit.scan();
        kit.edit(SessionKit.C, "MARK();\n");
        kit.session.refresh();
        kit.scheduler.advance(24 * 60 * RETRY);
        assertEquals(List.of(), List.copyOf(requests.subList(before, requests.size())));
    }

    @Test
    public void afterAChangeOfTheServerTheOldOneIsNotAskedAnyMore() throws Exception
    {
        try (FakeSonar second = new FakeSonar())
        {
            second.put("main", new Issue("s2", SessionKit.C, 2));
            kit.activate();
            kit.save(SessionKit.A, "MARK();\n");
            kit.host.setServerUrl(second.http.url());
            kit.session.settingsChanged();
            kit.scheduler.run();
            assertEquals(List.of("s2@2"), kit.shown(SessionKit.C));
            assertNothingIsAsked();
        }
    }

    @Test
    public void aRunningReadingOfTheOldServerIsGivenUp() throws Exception
    {
        kit.activate();
        List<String> requests = kit.sonar.http.requests();
        int[] before = new int[1];
        kit.host.afterSource.set(() ->
        {
            kit.session.workWithoutServer(true);
            kit.scheduler.run();
            before[0] = requests.size();
        });
        kit.save(SessionKit.A, "MARK();\n");
        assertTrue(before[0] > 0);
        assertEquals(before[0], requests.size());
    }

    @Test
    public void onlyTheServerTheProjectIsBoundToIsAsked() throws Exception
    {
        try (FakeSonar second = new FakeSonar())
        {
            kit.host.setRefresh(15 * RETRY);
            kit.activate();
            // The session is told a little later.
            kit.host.setServerUrl(second.http.url());
            kit.scheduler.advance(15 * RETRY);
            assertEquals(List.of(), second.http.requests());

            kit.session.settingsChanged();
            kit.scheduler.run();
            assertEquals(ListState.Kind.LOADED, kit.session.state().list().kind());
            assertFalse(second.http.requests().isEmpty());
        }
    }

    @Test
    public void aLookAtHeadThatBeganEarlierDoesNotCount()
    {
        kit.sonar.branches.add("other");
        kit.activate();
        long loads = kit.sonar.requests(SEARCH);
        kit.host.afterSettings.set(SessionKit.step(() ->
        {
            kit.repository.branch("other");
            kit.session.headMayHaveChanged();
            kit.scheduler.advance(ProjectSession.HEAD_PAUSE);
            return null;
        }));
        kit.session.settingsChanged();
        kit.scheduler.run();
        assertEquals("other", kit.session.state().scope().scope().branch());
        assertEquals("only the new branch is loaded", loads + 1, kit.sonar.requests(SEARCH));
    }

    @Test
    public void theLastDecisionAboutTheServerStays()
    {
        kit.activate();
        kit.host.beforeStoring.set(() ->
        {
            kit.session.workWithoutServer(false);
            kit.scheduler.run();
        });
        kit.session.workWithoutServer(true);
        kit.scheduler.run();
        assertFalse(kit.host.withoutServer);
        assertEquals(BindingState.Kind.BOUND, kit.session.state().binding().kind());
    }
}
