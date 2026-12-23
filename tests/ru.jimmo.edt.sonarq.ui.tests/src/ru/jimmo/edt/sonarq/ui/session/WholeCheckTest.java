/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.localanalysis.AnalysisProgress;
import ru.jimmo.edt.sonarq.core.localanalysis.CheckStage;
import ru.jimmo.edt.sonarq.core.localanalysis.EngineProgress;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.model.IssueQuery;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.state.Completeness;

/** Tests for the check of the whole project without a server. */
public class WholeCheckTest
{
    private static final String MORE = SessionKit.TEXT + "MARK(2);\n";

    private static final Instant CHECKED = Instant.parse("2026-12-22T17:12:00Z");

    private SessionKit kit;

    @Before
    public void setUp() throws Exception
    {
        kit = new SessionKit();
        kit.host.withoutServer = true;
        kit.activate();
        kit.host.whole = found(issue("a", SessionKit.A), issue("b", SessionKit.B));
    }

    @After
    public void tearDown()
    {
        kit.close();
    }

    /** The report names a rule without its repository. */
    private SonarIssue issue(String key, String path)
    {
        return issue(key, path, 2);
    }

    private SonarIssue issue(String key, String path, int line)
    {
        String rule = FakeSonar.RULE.substring(FakeSonar.RULE.indexOf(':') + 1);
        return new SonarIssue(key, rule, SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL,
            kit.host.name() + ':' + path, "found", line);
    }

    private static IssueSnapshot found(SonarIssue... issues)
    {
        return new IssueSnapshot(new IssueQuery("p", null), List.of(issues), issues.length, CHECKED);
    }

    /** The most severe issues of many. */
    private static IssueSnapshot selected(SonarIssue... issues)
    {
        return new IssueSnapshot(new IssueQuery("p", null), List.of(issues), issues.length + 5, CHECKED,
            Map.of(SonarSeverity.MINOR, 5));
    }

    /** Saves a module in the middle of the check, as an editor does. */
    private Runnable saving(String path, String text)
    {
        return SessionKit.step(() ->
        {
            kit.repository.write(path, text);
            kit.session.filesChanged(FileChanges.written(path));
            return null;
        });
    }

    private void check()
    {
        kit.session.checkWholeProject();
        kit.scheduler.run();
    }

    @Test
    public void theResultTakesThePlaceOfTheListOfAServer()
    {
        assertEquals(ListState.Kind.EMPTY, kit.session.state().list().kind());
        check();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        assertEquals(ListState.Kind.LOADED, kit.session.state().list().kind());
        assertEquals(CHECKED, kit.session.issues().baseline().loadedAt());
        assertEquals(FakeSonar.RULE, kit.file(SessionKit.A).issues().getFirst().issue().ruleKey());
        assertTrue(kit.sonar.http.requests().isEmpty());
    }

    @Test
    public void laterChangesAreComparedWithTheCheckedText() throws Exception
    {
        check();
        kit.save(SessionKit.A, "// zero\n" + MORE);
        kit.scan();
        assertEquals("the known issue moved, the new one is added", List.of("a@3", "live@5"),
            kit.shown(SessionKit.A));
        kit.save(SessionKit.A, "// nothing\n");
        kit.scan();
        assertEquals("fixed", List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
    }

    @Test
    public void aModuleChangedBeforeTheCheckIsComparedWithThatText() throws Exception
    {
        kit.save(SessionKit.A, MORE);
        kit.scan();
        kit.host.whole = found(issue("a", SessionKit.A));
        check();
        kit.save(SessionKit.A, "// zero\n" + MORE);
        kit.scan();
        assertEquals("the check saw line 4 and did not report it", List.of("a@3"), kit.shown(SessionKit.A));
    }

    /** The installation takes minutes, and the analyzer reads the files only after it. */
    @Test
    public void aModuleSavedDuringTheInstallationIsComparedWithTheTextTheAnalyzerSaw() throws Exception
    {
        kit.host.duringInstallation.set(saving(SessionKit.A, "// zero\n" + SessionKit.TEXT));
        kit.host.whole = found(issue("a", SessionKit.A, 3));
        check();
        kit.scan();
        assertEquals(List.of("a@3"), kit.shown(SessionKit.A));
        assertEquals(Set.of(), kit.session.state().list().uncovered());
        kit.save(SessionKit.A, "// zero\n// zero\n" + SessionKit.TEXT);
        kit.scan();
        assertEquals("moved once", List.of("a@4"), kit.shown(SessionKit.A));
    }

    /** Nobody knows which text the analyzer read. */
    @Test
    public void aModuleSavedWhileTheAnalyzerWorksIsAnalysedLiveInstead() throws Exception
    {
        kit.host.duringCheck.set(saving(SessionKit.A, "// zero\n" + SessionKit.TEXT));
        check();
        kit.scan();
        assertEquals("the result for it is dropped", List.of("live@3"), kit.shown(SessionKit.A));
        assertEquals("the others stay", List.of("b@2"), kit.shown(SessionKit.B));
        assertEquals(Set.of(SessionKit.A), kit.session.state().list().uncovered());

        kit.host.whole = found(issue("a", SessionKit.A, 3), issue("b", SessionKit.B));
        check();
        assertEquals("the next check covers it", List.of("a@3"), kit.shown(SessionKit.A));
        assertEquals(Set.of(), kit.session.state().list().uncovered());
    }

    @Test
    public void aModuleThatIsAsInGitAgainIsAnalysedLiveToo() throws Exception
    {
        kit.save(SessionKit.A, MORE);
        kit.scan();
        kit.host.duringCheck.set(saving(SessionKit.A, SessionKit.TEXT));
        check();
        kit.scan();
        assertEquals(List.of("live@2"), kit.shown(SessionKit.A));
        assertEquals("it is not a change of the user", Set.of(),
            kit.session.state().changes().scope().paths());
    }

    @Test
    public void aCheckLimitedBySettingsDoesNotCountAsAFullOne()
    {
        kit.host.limited = true;
        check();
        assertEquals(Completeness.PARTIAL, kit.session.issues().baseline().completeness());
        kit.host.whole = found(issue("b", SessionKit.B));
        check();
        assertEquals("every check stands for itself", List.of(), kit.shown(SessionKit.A));
        kit.host.limited = false;
        check();
        assertEquals(Completeness.COMPLETE, kit.session.issues().baseline().completeness());
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
    }

    /** The engine saw the whole project, so what its result lacks is fixed or gave way to something more severe. */
    @Test
    public void aRepeatedCheckShowsExactlyItsOwnSelection()
    {
        for (int round = 0; round < 3; round++)
        {
            kit.host.whole = selected(issue("a" + round, SessionKit.A), issue("b", SessionKit.B));
            check();
            assertEquals(List.of("a" + round + "@2"), kit.shown(SessionKit.A));
            assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
        }
        kit.host.whole = selected(issue("b", SessionKit.B));
        check();
        assertEquals("fixed", List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
        assertEquals(1, kit.session.issues().baseline().loaded());
        assertEquals(6, kit.session.issues().baseline().serverTotal());
    }

    @Test
    public void aSelectionReplacesACompleteResultAndTheReverse()
    {
        check();
        kit.host.whole = selected(issue("b2", SessionKit.B));
        check();
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of("b2@2"), kit.shown(SessionKit.B));
        assertEquals(Completeness.TRUNCATED, kit.session.issues().baseline().completeness());
        assertFalse(kit.session.issues().baseline().stale());
        assertEquals(ListState.Kind.LOADED, kit.session.state().list().kind());

        kit.host.whole = found(issue("a", SessionKit.A));
        check();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        assertEquals(List.of(), kit.shown(SessionKit.B));
        assertEquals(Completeness.COMPLETE, kit.session.issues().baseline().completeness());
    }

    @Test
    public void afterARepeatedSelectionChangesAreComparedWithTheNewOne() throws Exception
    {
        kit.host.whole = selected(issue("a", SessionKit.A), issue("b", SessionKit.B));
        check();
        kit.save(SessionKit.A, "// nothing\n");
        kit.scan();
        assertEquals("fixed since the check", 1, kit.file(SessionKit.A).hidden().size());

        kit.host.whole = selected(issue("b", SessionKit.B));
        check();
        kit.scan();
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals("the new check did not see it at all", List.of(), kit.file(SessionKit.A).hidden());

        kit.save(SessionKit.B, "// zero\n" + MORE);
        kit.scan();
        assertEquals(List.of("b@3", "live@5"), kit.shown(SessionKit.B));
    }

    @Test
    public void anOpenModuleIsAnalysedLiveAlthoughItIsNotChanged()
    {
        kit.session.editorChanged(SessionKit.C, SessionKit.TEXT, false);
        kit.scheduler.run();
        assertEquals(List.of("live@2"), kit.shown(SessionKit.C));
        assertEquals(LiveState.COMPLETE, kit.file(SessionKit.C).liveState());
        assertEquals(0, kit.session.state().changes().modules());
        kit.session.editorClosed(SessionKit.C);
        kit.scheduler.run();
        assertEquals(List.of(), kit.shown(SessionKit.C));
    }

    @Test
    public void aRefreshWithoutAServerChecksTheWholeProject()
    {
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals(1, kit.host.checks);
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        assertTrue(kit.sonar.http.requests().isEmpty());
    }

    @Test
    public void aRefreshDuringTheCheckDoesNotStartAnotherOne()
    {
        kit.host.duringCheck.set(() ->
        {
            kit.session.refresh();
            kit.scheduler.run();
        });
        check();
        assertEquals(1, kit.host.checks);
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    /** The check ends before the surroundings, which a refresh reads first, are there. */
    @Test
    public void aRefreshAsTheCheckEndsDoesNotStartAnotherOne()
    {
        kit.host.duringCheck.set(kit.session::refresh);
        check();
        assertEquals(1, kit.host.checks);
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void aRefreshWhileTheCheckIsStoppingDoesNotStartAnotherOne()
    {
        kit.host.duringCheck.set(() ->
        {
            kit.session.cancelRefresh();
            kit.session.refresh();
        });
        check();
        assertEquals(1, kit.host.checks);
        assertFalse(kit.session.state().list().isLoading());
    }

    /** The worker still writes its report then. */
    @Test
    public void aCancelledCheckIsOccupiedUntilItsWorkerEnds()
    {
        kit.host.duringCheck.set(() ->
        {
            kit.session.cancelRefresh();
            kit.scheduler.run();
            assertTrue(kit.session.state().list().stopping());
            assertTrue(kit.session.state().list().isLoading());
            kit.session.checkWholeProject();
            kit.scheduler.run();
            assertEquals("no second one", 1, kit.host.checks);
        });
        check();
        assertFalse(kit.session.state().list().stopping());
        assertFalse(kit.session.state().list().isLoading());
        assertEquals("the result of the cancelled one is not used", List.of(), kit.shown(SessionKit.A));
        check();
        assertEquals(2, kit.host.checks);
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void aFailureKeepsTheEarlierListAndItsText()
    {
        check();
        kit.host.whole = null;
        check();
        ListState list = kit.session.state().list();
        assertEquals(ListState.Kind.STALE, list.kind());
        assertEquals(FailureKind.OTHER, list.failure());
        assertTrue(list.detail(), list.detail().startsWith("The engine is broken"));
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void theCheckCanBeCancelled()
    {
        kit.session.checkWholeProject();
        kit.session.cancelRefresh();
        kit.scheduler.run();
        assertNull(kit.session.state().list().progress());
        assertNull(kit.session.state().list().failure());
        assertEquals(List.of(), kit.shown(SessionKit.A));
        check();
        assertEquals("and started again", List.of("a@2"), kit.shown(SessionKit.A));
    }

    private ListState.Progress progress()
    {
        kit.scheduler.run();
        return kit.session.state().list().progress();
    }

    @Test
    public void theDownloadOfTheEngineIsToldUntilItIsThere()
    {
        List<Boolean> installing = new ArrayList<>();
        kit.engines.installed = false;
        kit.host.duringInstallation.set(() -> installing.add(progress().installing()));
        kit.host.duringCheck.set(() -> installing.add(progress().installing()));
        check();
        assertEquals(List.of(true, false), installing);
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));

        installing.clear();
        kit.engines.installed = true;
        kit.host.duringInstallation.set(() -> installing.add(progress().installing()));
        check();
        assertEquals(List.of(false), installing);
    }

    private void tell(int done, long elapsed, long remaining)
    {
        ((AnalysisProgress)kit.host.checkMonitor).analyzed(new EngineProgress(done, 2184, elapsed, remaining));
    }

    private static ListState.Progress checking(int done, CheckStage stage)
    {
        return new ListState.Progress(done, 2184, false, null, stage);
    }

    @Test
    public void theProgressOfTheEngineIsToldStageByStage()
    {
        List<ListState.Progress> told = new ArrayList<>();
        kit.host.duringCheck.set(() ->
        {
            told.add(progress());
            tell(665, 25, 57);
            told.add(progress());
            kit.scheduler.advance(1000);
            tell(2180, 107, 0);
            told.add(progress());
            kit.scheduler.advance(1000);
            tell(2184, 107, 0);
            told.add(progress());
        });
        check();
        assertEquals(List.of(new ListState.Progress(0, 0), checking(665, CheckStage.analyzing(1)),
            checking(2180, CheckStage.LAST_FILES), new ListState.Progress(0, 0, false, null, CheckStage.LISTING)),
            told);
        assertNull(kit.session.state().list().progress());
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void fastUpdatesAreToldTwiceASecondAndTheNewestIsNotLost()
    {
        List<Integer> told = new ArrayList<>();
        kit.host.duringCheck.set(() ->
        {
            tell(100, 1, 20);
            told.add(progress().loaded());
            for (int done = 101; done <= 200; done++)
            {
                tell(done, 1, 20);
            }
            kit.scheduler.advance(CheckMonitor.REPORT_PAUSE - 1);
            told.add(progress().loaded());
            kit.scheduler.advance(1);
            told.add(progress().loaded());
        });
        check();
        assertEquals(List.of(100, 100, 200), told);
    }

    @Test
    public void aCancelledOrReplacedCheckShowsNoProgress()
    {
        kit.host.duringCheck.set(() ->
        {
            tell(665, 25, 57);
            kit.scheduler.run();
            tell(700, 26, 55);
            kit.session.cancelRefresh();
            kit.scheduler.advance(1000);
            assertTrue(kit.session.state().list().stopping());
            assertEquals(new ListState.Progress(0, 0), progress());
        });
        check();
        AnalysisProgress old = (AnalysisProgress)kit.host.checkMonitor;
        old.analyzed(new EngineProgress(800, 2184, 27, 50));
        kit.scheduler.advance(1000);
        assertNull(progress());

        kit.host.duringCheck.set(() ->
        {
            old.analyzed(new EngineProgress(900, 2184, 28, 45));
            kit.scheduler.advance(1000);
            assertEquals(new ListState.Progress(0, 0), progress());
        });
        check();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void theEarlierListStaysDuringARepeatedCheck()
    {
        check();
        kit.host.duringCheck.set(() ->
        {
            tell(665, 25, 57);
            assertEquals(checking(665, CheckStage.analyzing(1)), progress());
            assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        });
        check();
        assertNull(progress());
    }

    @Test
    public void theDeletionOfTheEngineStopsTheCheck()
    {
        kit.host.duringCheck.set(() ->
        {
            kit.session.stopDownloadedEngine();
            kit.scheduler.run();
            assertTrue(kit.session.state().list().stopping());
        });
        check();
        assertEquals("the result is not used", List.of(), kit.shown(SessionKit.A));
        check();
        assertEquals("and started again", List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void withAServerNothingIsChecked()
    {
        check();
        kit.session.workWithoutServer(false);
        kit.scheduler.run();
        assertEquals("the list of the server", List.of("a2@2"), kit.shown(SessionKit.A));
        int before = kit.host.checks;
        check();
        assertEquals(before, kit.host.checks);
    }

    @Test
    public void aLoadOfTheServerCanBeCancelled()
    {
        kit.session.workWithoutServer(false);
        kit.scheduler.run();
        kit.session.refresh();
        kit.session.cancelRefresh();
        kit.scheduler.run();
        assertNull(kit.session.state().list().progress());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
    }
}
