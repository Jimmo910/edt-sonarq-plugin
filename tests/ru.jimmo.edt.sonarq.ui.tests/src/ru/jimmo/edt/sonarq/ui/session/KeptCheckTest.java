/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.model.IssueQuery;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.state.Completeness;

/** Tests that the last check of the whole project comes back after a restart. */
public class KeptCheckTest
{
    private static final String MORE = SessionKit.TEXT + "MARK(2);\n";

    private static final Instant CHECKED = Instant.parse("2026-12-22T17:12:00.123456Z");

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

    private SonarIssue issue(String key, String path)
    {
        String rule = FakeSonar.RULE.substring(FakeSonar.RULE.indexOf(':') + 1);
        return new SonarIssue(key, rule, SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL,
            kit.host.name() + ':' + path, "found", 2);
    }

    private static IssueSnapshot found(SonarIssue... issues)
    {
        return new IssueSnapshot(new IssueQuery("p", null), List.of(issues), issues.length, CHECKED);
    }

    private void check()
    {
        kit.session.checkWholeProject();
        kit.scheduler.run();
    }

    /** Begins the next session, as after a restart of EDT. */
    private void begin()
    {
        kit.create(kit.scheduler, ChangedModules.LIMIT);
        kit.activate();
        kit.scan();
    }

    private void restart()
    {
        kit.end();
        begin();
    }

    private Path module(String path)
    {
        return kit.repository.root().resolve(path);
    }

    private Path keptFile() throws IOException
    {
        try (Stream<Path> files = Files.list(kit.folder.resolve("cache").resolve("checks")))
        {
            return files.findFirst().orElseThrow();
        }
    }

    private ListState list()
    {
        return kit.session.state().list();
    }

    private void assertNothingCameBack()
    {
        assertEquals(ListState.Kind.EMPTY, list().kind());
        assertFalse(kit.session.issues().baseline().isLoaded());
        assertEquals(List.of(), kit.shown(SessionKit.B));
    }

    @Test
    public void theResultComesBackWithItsTime()
    {
        check();
        restart();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
        assertEquals(FakeSonar.RULE, kit.file(SessionKit.A).issues().getFirst().issue().ruleKey());
        assertEquals(ListState.Kind.CACHED, list().kind());
        assertEquals(Set.of(), list().uncovered());
        assertEquals(CHECKED, kit.session.issues().baseline().loadedAt());
        assertEquals(Completeness.COMPLETE, kit.session.issues().baseline().completeness());
        assertFalse(kit.session.issues().baseline().stale());
        assertEquals("it was not checked again", 1, kit.host.checks);
    }

    @Test
    public void aLimitedResultStaysALimitedOne()
    {
        kit.host.limited = true;
        check();
        restart();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        assertEquals(Completeness.PARTIAL, kit.session.issues().baseline().completeness());
    }

    @Test
    public void aModuleChangedMeanwhileIsComparedWithTheTextOfGit() throws Exception
    {
        check();
        kit.end();
        kit.repository.write(SessionKit.A, "// zero\n" + MORE);
        kit.create(kit.scheduler, ChangedModules.LIMIT);
        List<String> seen = new ArrayList<>();
        kit.session.addListener((state, issues) -> seen.addAll(kit.shown(SessionKit.A)));
        kit.activate();
        kit.scan();
        assertEquals(List.of("a@3", "live@5"), kit.shown(SessionKit.A));
        assertFalse("never at the place in the old text", seen.contains("a@2"));
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
        assertEquals("the check did not see its text", Set.of(SessionKit.A), list().uncovered());
    }

    /** The only issue is gone, and nobody has looked for new ones. */
    @Test
    public void aComparedModuleDoesNotCountAsChecked() throws Exception
    {
        check();
        kit.end();
        kit.host.setLive(false);
        kit.repository.write(SessionKit.A, "// one\nMARK(2);\n// three\n");
        kit.repository.remoteBranch("main", kit.repository.commit());
        begin();
        assertEquals(Set.of(), kit.session.state().changes().scope().paths());
        assertEquals(Set.of(SessionKit.A), list().uncovered());
    }

    /** The scan of git and the live analysis have nothing to do with these modules. */
    @Test
    public void afterACheckoutTheModulesAreComparedAgain() throws Exception
    {
        check();
        restart();
        checkoutWithAnotherText();
        assertEquals(List.of("a@3"), kit.shown(SessionKit.A));
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
        assertEquals(ListState.Kind.STALE, list().kind());
        assertTrue(kit.session.issues().baseline().stale());
        assertEquals(CHECKED, kit.session.issues().baseline().loadedAt());
        assertEquals(1, kit.host.checks);
    }

    /** Git keeps local changes when another branch is checked out. */
    @Test
    public void afterACheckoutATextGitNeverHadIsStillKnown() throws Exception
    {
        kit.host.setLive(false);
        kit.save(SessionKit.A, SessionKit.TEXT + "// mine\n");
        kit.scan();
        check();
        kit.save(SessionKit.A, "// zero\n" + SessionKit.TEXT + "// mine\n");
        kit.scan();
        assertEquals(List.of("a@3"), kit.shown(SessionKit.A));
        for (String branch : List.of("other", "third"))
        {
            checkout(branch);
            assertEquals(branch, List.of("a@3"), kit.shown(SessionKit.A));
            assertEquals(Set.of(SessionKit.A), list().uncovered());
        }
    }

    @Test
    public void afterACheckoutTheIssuesOfAnIncompleteCheckStay() throws Exception
    {
        kit.host.whole = incomplete(issue("a", SessionKit.A), issue("b", SessionKit.B));
        check();
        checkout("other");
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
        assertEquals(Completeness.TRUNCATED, kit.session.issues().baseline().completeness());
    }

    @Test
    public void afterACheckoutTheIssuesOfAModuleTheBranchLacksAreGone() throws Exception
    {
        check();
        kit.repository.branch("other");
        Files.delete(module(SessionKit.A));
        kit.repository.remoteBranch("main", kit.repository.commit());
        noticeCheckout();
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
        assertEquals(ListState.Kind.STALE, list().kind());
    }

    @Test
    public void aRepeatedIncompleteCheckShowsTheSameAsAfterARestart()
    {
        kit.host.whole = incomplete(issue("a", SessionKit.A), issue("b", SessionKit.B));
        check();
        kit.host.whole = incomplete(issue("b", SessionKit.B));
        check();
        for (String when : List.of("after the check", "after a restart"))
        {
            assertEquals(when, List.of(), kit.shown(SessionKit.A));
            assertEquals(when, List.of("b@2"), kit.shown(SessionKit.B));
            assertEquals(when, 1, kit.session.issues().baseline().loaded());
            assertEquals(when, 20_000, kit.session.issues().baseline().serverTotal());
            restart();
        }
    }

    /** The kept list is complete, the new one is not. */
    @Test
    public void anIncompleteCheckReplacesACompleteKeptOne()
    {
        check();
        restart();
        kit.host.whole = incomplete(issue("b2", SessionKit.B));
        check();
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of("b2@2"), kit.shown(SessionKit.B));
        assertEquals(ListState.Kind.LOADED, list().kind());
        assertFalse(kit.session.issues().baseline().stale());
        restart();
        assertEquals(List.of("b2@2"), kit.shown(SessionKit.B));
    }

    private static IssueSnapshot incomplete(SonarIssue... issues)
    {
        return new IssueSnapshot(new IssueQuery("p", null), List.of(issues), 20_000, CHECKED);
    }

    private void checkout(String newBranch) throws Exception
    {
        kit.repository.branch(newBranch);
        noticeCheckout();
    }

    private void noticeCheckout()
    {
        kit.session.headMayHaveChanged();
        kit.scheduler.advance(ProjectSession.HEAD_PAUSE);
        kit.scan();
    }

    private void checkoutWithAnotherText() throws Exception
    {
        kit.repository.branch("other");
        kit.repository.write(SessionKit.A, "// zero\n" + SessionKit.TEXT);
        kit.repository.remoteBranch("main", kit.repository.commit());
        noticeCheckout();
    }

    /** The last result could not be written. */
    @Test
    public void afterACheckoutAnOlderResultDoesNotComeBack() throws Exception
    {
        check();
        Path kept = keptFile();
        // The next result cannot be written.
        Files.createDirectory(kept.resolveSibling(kept.getFileName() + ".tmp"));
        kit.host.whole = found(issue("b2", SessionKit.B));
        check();
        assertEquals(List.of("b2@2"), kit.shown(SessionKit.B));
        assertFalse("it is not the last one any more", Files.exists(kept));
        checkout("other");
        assertEquals(List.of("b2@2"), kit.shown(SessionKit.B));
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(ListState.Kind.STALE, list().kind());
        restart();
        assertNothingCameBack();
    }

    @Test
    public void anUnsavedModuleIsComparedAtOnce()
    {
        check();
        kit.end();
        kit.create(kit.scheduler, 0);
        List<String> seen = new ArrayList<>();
        kit.session.addListener((state, issues) -> seen.addAll(kit.shown(SessionKit.A)));
        kit.session.editorChanged(SessionKit.A, "// zero\n" + SessionKit.TEXT, true);
        kit.activate();
        assertEquals(List.of("a@3"), kit.shown(SessionKit.A));
        assertFalse(seen.contains("a@2"));
    }

    @Test
    public void onlySomeTextsAreReadAtOnce() throws Exception
    {
        int modules = CheckedTexts.MAX_READ_AT_ONCE + 30;
        List<String> paths = new ArrayList<>();
        for (int index = 0; index < modules; index++)
        {
            paths.add("src/CommonModules/M" + index + "/Module.bsl");
            kit.repository.write(paths.getLast(), SessionKit.TEXT);
        }
        kit.save(SessionKit.A, MORE);
        kit.scan();
        check();
        kit.end();
        kit.host.reads.clear();
        kit.create(kit.scheduler, 0);
        kit.activate();
        assertEquals(CheckedTexts.MAX_READ_AT_ONCE,
            kit.host.reads.values().stream().mapToInt(Integer::intValue).sum());
        assertTrue("those with issues come first", kit.host.reads.containsKey(SessionKit.A));
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    /** As after a pull: git does not take the module for a change of the user. */
    @Test
    public void aModuleChangedByACommitIsComparedToo() throws Exception
    {
        check();
        kit.end();
        kit.repository.write(SessionKit.A, "// zero\n" + MORE);
        kit.repository.remoteBranch("main", kit.repository.commit());
        begin();
        assertEquals(List.of("a@3", "live@5"), kit.shown(SessionKit.A));
        assertEquals(Set.of(), kit.session.state().changes().scope().paths());
        assertEquals(ListState.Kind.CACHED, list().kind());
    }

    @Test
    public void theIssuesAreMovedEvenWithoutTheLiveAnalysis() throws Exception
    {
        check();
        kit.end();
        kit.repository.write(SessionKit.A, "// zero\n" + MORE);
        kit.create(kit.scheduler, 0);
        kit.activate();
        kit.scan();
        assertEquals(List.of("a@3"), kit.shown(SessionKit.A));
    }

    @Test
    public void aModuleWithoutItsCheckedTextIsNotCovered() throws Exception
    {
        kit.save(SessionKit.A, MORE);
        check();
        kit.end();
        kit.repository.write(SessionKit.A, "// zero\n" + MORE);
        begin();
        assertEquals(List.of("live@3", "live@5"), kit.shown(SessionKit.A));
        assertEquals(Set.of(SessionKit.A), list().uncovered());
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
    }

    @Test
    public void aModuleChangedAfterTheRestartIsComparedWithTheCheckedText() throws Exception
    {
        kit.save(SessionKit.A, MORE);
        kit.scan();
        check();
        restart();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        kit.save(SessionKit.A, "// zero\n" + MORE);
        kit.scan();
        assertEquals("the check saw the last line and did not report it", List.of("a@3"), kit.shown(SessionKit.A));
    }

    /** Some tools give a file its old time back. */
    @Test
    public void aModuleWithIssuesIsReadEvenIfItLooksTheSame() throws Exception
    {
        check();
        kit.end();
        FileTime time = Files.getLastModifiedTime(module(SessionKit.A));
        kit.repository.write(SessionKit.A, "MARK();\n// one\n// three\n");
        Files.setLastModifiedTime(module(SessionKit.A), time);
        begin();
        List<String> shown = kit.shown(SessionKit.A);
        assertEquals(1, shown.size());
        assertTrue(shown.toString(), shown.getFirst().endsWith("@1"));
    }

    @Test
    public void aDeletedAndARenamedModuleLoseTheirIssues() throws Exception
    {
        check();
        kit.end();
        String renamed = "src/CommonModules/D/Module.bsl";
        Files.createDirectories(module(renamed).getParent());
        Files.move(module(SessionKit.A), module(renamed));
        Files.delete(module(SessionKit.B));
        begin();
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of(), kit.shown(SessionKit.B));
        assertEquals(List.of("live@2"), kit.shown(renamed));
        assertEquals(Set.of(renamed), list().uncovered());
    }

    @Test
    public void onAnotherBranchTheResultIsAnOldOne() throws Exception
    {
        check();
        kit.end();
        kit.repository.branch("other");
        begin();
        assertEquals(ListState.Kind.STALE, list().kind());
        assertTrue(kit.session.issues().baseline().stale());
        assertEquals(CHECKED, kit.session.issues().baseline().loadedAt());
        assertEquals("the module is the same", List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void aResultOfOtherConditionsIsNotUsed()
    {
        CheckConditions used = kit.host.conditions;
        check();
        kit.host.conditions = new CheckConditions("1.1", used.rules());
        restart();
        assertNothingCameBack();
        kit.host.conditions = new CheckConditions(used.engine(), "some");
        restart();
        assertNothingCameBack();
        kit.host.conditions = used;
        restart();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void aResultOfUnknownConditionsIsNotKept()
    {
        check();
        CheckConditions used = kit.host.conditions;
        kit.host.duringInstallation.set(() -> kit.host.conditions = new CheckConditions("1.0", "some"));
        kit.host.duringCheck.set(() -> kit.host.conditions = used);
        check();
        restart();
        assertNothingCameBack();
    }

    @Test
    public void aResultIsNotKeptWhenTheEngineOfTheSettingsBecameAnotherOne()
    {
        CheckConditions used = kit.host.conditions;
        CheckConditions other = new CheckConditions("1.1", used.rules());
        kit.host.duringCheck.set(() -> kit.host.conditions = other);
        check();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        for (CheckConditions now : List.of(other, used))
        {
            kit.host.conditions = now;
            restart();
            assertNothingCameBack();
        }
    }

    @Test
    public void aDamagedFileIsNoObstacle() throws Exception
    {
        check();
        kit.end();
        Files.writeString(keptFile(), "damaged");
        begin();
        assertNothingCameBack();
        check();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void aCheckStartedMeanwhileWins()
    {
        check();
        kit.host.whole = found(issue("b2", SessionKit.B));
        kit.host.onConditions.set(() ->
        {
            kit.session.checkWholeProject();
            kit.scheduler.run();
        });
        restart();
        assertEquals(2, kit.host.checks);
        assertEquals(ListState.Kind.LOADED, list().kind());
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of("b2@2"), kit.shown(SessionKit.B));
        restart();
        assertEquals("and it is kept", List.of("b2@2"), kit.shown(SessionKit.B));
    }

    @Test
    public void whenTheCheckStartedMeanwhileFailsTheKeptOneIsShown()
    {
        check();
        kit.host.whole = null;
        kit.host.onConditions.set(() ->
        {
            kit.session.checkWholeProject();
            kit.scheduler.run();
        });
        restart();
        assertEquals(2, kit.host.checks);
        assertEquals(ListState.Kind.STALE, list().kind());
        assertEquals(FailureKind.OTHER, list().failure());
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    /** The kept result is still being read when the check ends, but does not come back over it. */
    @Test
    public void anIncompleteCheckStartedMeanwhileReplacesACompleteKeptOne()
    {
        check();
        kit.host.whole = incomplete(issue("b2", SessionKit.B));
        kit.host.onConditions.set(() ->
        {
            kit.session.checkWholeProject();
            kit.scheduler.run();
        });
        restart();
        assertEquals(2, kit.host.checks);
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of("b2@2"), kit.shown(SessionKit.B));
        assertFalse(list().isLoading());
        restart();
        assertEquals("it is the kept one now", List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of("b2@2"), kit.shown(SessionKit.B));
        assertEquals(CHECKED, kit.session.issues().baseline().loadedAt());
    }

    /** The reading may take long. */
    @Test
    public void aCancelledOrFailedCheckDoesNotWaitForTheKeptResult()
    {
        check();
        IssueSnapshot found = kit.host.whole;
        kit.host.whole = null;
        kit.host.onConditions.set(() ->
        {
            check();
            assertEquals("failed", ListState.Kind.STALE, list().kind());
            assertFalse(list().isLoading());
            kit.host.whole = found;
            check();
            assertTrue("the result waits", list().isLoading());
            kit.session.cancelRefresh();
            kit.scheduler.run();
            assertFalse("cancelled", list().isLoading());
        });
        restart();
        assertEquals(3, kit.host.checks);
        assertFalse(list().isLoading());
        assertEquals("the kept one is shown", List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void withAServerTheResultIsForgotten()
    {
        check();
        kit.session.workWithoutServer(false);
        kit.scheduler.run();
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
        kit.session.workWithoutServer(true);
        kit.scheduler.run();
        assertNothingCameBack();
        restart();
        assertNothingCameBack();
    }

    @Test
    public void aFailureToKeepTheResultDoesNotMatter() throws Exception
    {
        Files.createDirectories(kit.folder.resolve("cache"));
        Files.writeString(kit.folder.resolve("cache").resolve("checks"), "not a folder");
        check();
        assertEquals(ListState.Kind.LOADED, list().kind());
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        restart();
        assertNothingCameBack();
    }
}
