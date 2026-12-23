/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.jgit.lib.RefUpdate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.live.LiveEngineState;
import ru.jimmo.edt.sonarq.core.live.LiveFailure;
import ru.jimmo.edt.sonarq.core.live.LiveResult.Status;
import ru.jimmo.edt.sonarq.core.live.MirrorChanges;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus.OffReason;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus.Problem;
import ru.jimmo.edt.sonarq.ui.session.FakeEngines.FakeAnalyzer;
import ru.jimmo.edt.sonarq.ui.session.FakeEngines.Request;
import ru.jimmo.edt.sonarq.ui.session.FakeSonar.Issue;
import ru.jimmo.edt.sonarq.ui.session.FakeSonar.MergeRequest;

/** Tests for the changed files and the live analysis of a {@link ProjectSession}. */
public class ProjectSessionLiveTest
{
    /** {@link SessionKit#TEXT} with one more finding in line 4. */
    private static final String MORE = SessionKit.TEXT + "MARK(2);\n";

    private static final LiveFailure CRASH = new LiveFailure(LiveFailure.Reason.CRASHED, 1, "boom");

    private static final LiveFailure NO_FILE = new LiveFailure(LiveFailure.Reason.LAUNCH_FAILED, null, "no file");

    private static final String MODULE_A = SessionKit.A.substring("src/".length());

    private static final String MODULE_B = SessionKit.B.substring("src/".length());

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
    public void aSavedModuleIsComparedWithTheAnalysedText() throws Exception
    {
        kit.activate();
        kit.save(SessionKit.A, "// zero\n" + MORE);
        kit.scan();

        assertEquals(List.of("a2@3", "live@5"), kit.shown(SessionKit.A));
        assertEquals(LiveState.COMPLETE, kit.file(SessionKit.A).liveState());
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertEquals(Set.of(SessionKit.A), kit.session.state().changes().scope().paths());
        assertEquals("the analysed text and the current one", List.of(MODULE_A, MODULE_A), kit.asked());

        kit.save(SessionKit.A, "// one\n// three\n");
        assertEquals("the finding is gone", List.of(), kit.shown(SessionKit.A));
        assertEquals(1, kit.file(SessionKit.A).hidden().size());
        assertEquals("the analysed text is remembered", 3, kit.asked().size());
    }

    @Test
    public void filesChangedBeforeTheStartAreAnalysedToo() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.repository.commit();
        kit.repository.write(SessionKit.B, MORE);
        kit.activate();
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
        assertEquals(List.of("b2@2", "live@4"), kit.shown(SessionKit.B));
        assertEquals(2, kit.session.state().changes().analysed());
    }

    @Test
    public void aCancelledFirstLoadDoesNotHoldUpTheLiveAnalysis() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.sonar.beforeBranches = kit.session::cancelRefresh;
        // Here the request goes on after the cancellation; it must not leave a profile in the cache.
        kit.sonar.statuses.put("/api/qualityprofiles/search", 500);
        kit.activate();
        EngineStatus engine = kit.session.state().engine();
        assertEquals(EngineStatus.Kind.READY, engine.kind());
        assertTrue("the rules of the server are not known", engine.localRules());
        assertEquals(List.of("live@2", "live@4"), kit.shown(SessionKit.A));

        kit.sonar.beforeBranches = () ->
        {
        };
        kit.sonar.statuses.clear();
        kit.session.refresh();
        kit.scheduler.run();
        assertFalse("now they are", kit.session.state().engine().localRules());
        assertEquals(Set.of(FakeSonar.RULE), kit.engines.last().configuration.evaluatedRules());
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
    }

    @Test
    public void aFailedFirstLoadUsesTheLocalSettingsAndSaysSo() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.sonar.statuses.put("*", 500);
        kit.activate();
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertTrue(kit.session.state().engine().localRules());
    }

    @Test
    public void afterACancelledLoadTheCachedRulesAreUsed() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        String rules = kit.engines.last().configuration.fingerprint();
        kit.end();
        kit.create(kit.scheduler, ChangedModules.LIMIT);
        kit.sonar.beforeBranches = kit.session::cancelRefresh;
        kit.activate();
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertFalse(kit.session.state().engine().localRules());
        assertEquals(rules, kit.engines.last().configuration.fingerprint());
    }

    @Test
    public void aModuleThatIsNotChangedAnyMoreIsForgotten() throws Exception
    {
        kit.activate();
        kit.save(SessionKit.A, "// zero\n" + MORE);
        kit.scan();
        kit.save(SessionKit.A, SessionKit.TEXT);
        kit.scan();

        assertEquals(0, kit.session.state().changes().modules());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
        assertNull("nothing is known about its text", kit.file(SessionKit.A).text());
    }

    @Test
    public void anUnsavedModuleIsChanged()
    {
        kit.activate();
        kit.session.editorChanged(SessionKit.A, SessionKit.TEXT, false);
        kit.scheduler.run();
        assertEquals("an unchanged one is only read", 0, kit.engines.engines.size());
        assertEquals(LiveState.NOT_ANALYSED, kit.file(SessionKit.A).liveState());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
        assertFalse("its places are proven, so it can be suppressed",
            kit.file(SessionKit.A).issues().get(0).issue().lineAnchor().isEmpty());

        kit.edit(SessionKit.A, MORE);
        assertEquals(1, kit.session.state().changes().modules());
        assertEquals(Set.of(SessionKit.A), kit.session.state().changes().scope().paths());
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));

        kit.session.editorChanged(SessionKit.A, SessionKit.TEXT, false);
        kit.scheduler.run();
        assertEquals("the changes were dropped", 0, kit.session.state().changes().modules());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void onlyTheLastTextIsAnalysed()
    {
        kit.engines.answering = false;
        kit.activate();
        kit.edit(SessionKit.A, "MARK(1);\n");
        FakeAnalyzer engine = kit.engines.last();
        engine.answer(engine.open().get(0));
        kit.scheduler.run();
        Request first = engine.open().get(0);
        assertEquals("MARK(1);\n", first.text());

        kit.edit(SessionKit.A, "MARK(1);\nMARK(2);\n");
        kit.edit(SessionKit.A, "// nothing\n");
        assertTrue("withdrawn", first.answer().isCancelled());
        assertEquals("one at a time", 1, engine.open().size());
        assertEquals("// nothing\n", engine.open().get(0).text());

        engine.answer(engine.open().get(0));
        kit.scheduler.run();
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals("the old text was asked once", 1,
            engine.requests.stream().filter(request -> request.text().equals(SessionKit.TEXT)).count());
    }

    @Test
    public void aResultForAnOlderTextIsDropped()
    {
        kit.engines.answering = false;
        kit.activate();
        kit.edit(SessionKit.A, MORE);
        FakeAnalyzer engine = kit.engines.last();
        engine.answer(engine.open().get(0));
        kit.scheduler.run();

        // The answer comes when the user has gone on typing.
        Request late = engine.open().get(0);
        kit.session.editorChanged(SessionKit.A, "// nothing\n", true);
        engine.answer(late);
        kit.scheduler.run();
        assertEquals("only the place moved along", List.of(), kit.shown(SessionKit.A).stream()
            .filter(issue -> issue.startsWith("live")).toList());
        engine.answer(engine.open().get(0));
        kit.scheduler.run();
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(LiveState.COMPLETE, kit.file(SessionKit.A).liveState());
    }

    @Test
    public void anUndoneEditNeedsNoNewResult()
    {
        kit.activate();
        kit.edit(SessionKit.A, MORE);
        kit.edit(SessionKit.A, MORE + "// typing\n");
        kit.engines.last().answering = false;
        kit.edit(SessionKit.A, MORE + "// typing on\n");
        int asked = kit.asked().size();
        kit.edit(SessionKit.A, MORE + "// typing\n");
        assertEquals(asked, kit.asked().size());
        assertEquals(LiveState.COMPLETE, kit.file(SessionKit.A).liveState());
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
    }

    @Test
    public void theActiveModuleComesFirst() throws Exception
    {
        kit.engines.ready = false;
        kit.activate();
        kit.save(SessionKit.A, MORE);
        kit.save(SessionKit.B, MORE);
        kit.save(SessionKit.C, MORE);
        kit.scan();
        kit.session.editorChanged(SessionKit.B, MORE, false);
        kit.session.editorChanged(SessionKit.A, MORE, false);
        kit.session.editorActivated(SessionKit.B);
        kit.scheduler.run();
        kit.engines.last().tell(LiveEngineState.READY, null);
        kit.scheduler.run();
        assertEquals(List.of(MODULE_B, MODULE_A), kit.asked().stream().distinct().limit(2).toList());
    }

    @Test
    public void tooManyChangedModulesAreCounted() throws Exception
    {
        assertEquals(200, ChangedModules.LIMIT);
        kit.create(kit.scheduler, 2);
        for (int i = 0; i < 4; i++)
        {
            kit.repository.write("src/CommonModules/New" + i + "/Module.bsl", "MARK();\n");
        }
        kit.repository.write(SessionKit.B, MORE);
        kit.activate();
        ChangesState changes = kit.session.state().changes();
        assertEquals(5, changes.modules());
        assertEquals(2, changes.analysed());
        assertEquals(3, changes.leftOut());
        assertEquals(2, changes.chosen().size());
        assertEquals("the rest is known by name", 3, changes.skipped().size());
        assertEquals(2, kit.asked().stream().distinct().count());

        kit.edit(SessionKit.C, MORE);
        assertTrue("an edited one gets a place", kit.asked().contains(SessionKit.C.substring("src/".length())));
        assertEquals(2, kit.session.state().changes().analysed());
        assertEquals(6, kit.session.state().changes().modules());
    }

    @Test
    public void aSuppressedIssueDisappearsBeforeTheEngineAnswers()
    {
        kit.activate();
        kit.edit(SessionKit.A, MORE);
        kit.engines.last().answering = false;
        ProjectIssuesSnapshot[] projected = new ProjectIssuesSnapshot[1];
        kit.session.addProjector((snapshot, paths) -> projected[0] = snapshot);

        kit.edit(SessionKit.A,
            "// one\n// BSLLS:MagicNumber-off\nMARK();\n// BSLLS:MagicNumber-on\n// three\nMARK(2);\n");
        assertEquals(List.of("live@6"), kit.shown(SessionKit.A));
        assertEquals(1, kit.file(SessionKit.A).hidden().size());
        assertEquals("markers and annotations get the same", 1,
            projected[0].files().get(SessionKit.A).issues().size());

        kit.edit(SessionKit.A, MORE);
        assertEquals("undone", List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
    }

    @Test
    public void aDeletedLineTakesItsIssueAlong()
    {
        kit.activate();
        kit.edit(SessionKit.A, SessionKit.TEXT + "// four\n");
        kit.engines.last().answering = false;
        kit.edit(SessionKit.A, "// one\n// three\n// four\n");
        assertEquals(List.of(), kit.shown(SessionKit.A));
    }

    @Test
    public void bothListsAreComparedWhenTheirTextsDiffer() throws Exception
    {
        kit.sonar.mergeRequests.add(new MergeRequest("7", "feature", "main"));
        kit.sonar.sources.put("!7/" + SessionKit.A, MORE);
        kit.sonar.put("!7", new Issue("mr", SessionKit.A, 4));
        kit.repository.write(SessionKit.A, "// zero\n" + MORE + "MARK(3);\n");
        kit.activate();

        assertEquals(List.of("a2@3", "mr@5", "live@6"), kit.shown(SessionKit.A));
        assertEquals("three different texts", 3, kit.asked().size());
        assertEquals(LiveState.COMPLETE, kit.file(SessionKit.A).liveState());
    }

    @Test
    public void withoutTheAnalysedTextOnlyChangedLinesCount() throws Exception
    {
        kit.sonar.statuses.put("/api/sources/raw", 403);
        kit.activate();
        kit.save(SessionKit.A, MORE);
        kit.scan();
        assertEquals("the server knows line 2, and only line 4 is changed", List.of("live@4"),
            kit.shown(SessionKit.A).stream().filter(issue -> issue.startsWith("live")).toList());
        assertEquals("nothing is hidden", 0, kit.file(SessionKit.A).hidden().size());
    }

    @Test
    public void aDeletedModuleHasNoIssues() throws Exception
    {
        kit.activate();
        Files.delete(kit.repository.root().resolve(SessionKit.A));
        kit.session.filesChanged(FileChanges.deleted(SessionKit.A));
        kit.scan();
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertTrue(kit.session.state().changes().scope().paths().contains(SessionKit.A));
    }

    @Test
    public void withoutAKnownBaseOnlyEditedModulesAreAnalysed() throws Exception
    {
        kit.sonar.branches.set(0, "gone");
        kit.sonar.put("gone", new Issue("a2", SessionKit.A, 2));
        kit.repository.git().branchDelete().setBranchNames("main").setForce(true).call();
        RefUpdate remote = kit.repository.git().getRepository().updateRef("refs/remotes/origin/main");
        remote.setForceUpdate(true);
        remote.delete();
        kit.activate();
        assertEquals(LocalChanges.Problem.NO_BASE_BRANCH, kit.session.state().changes().problem());
        assertFalse(kit.session.state().changes().scope().known());

        kit.edit(SessionKit.A, MORE);
        assertEquals(1, kit.session.state().changes().modules());
        assertEquals(1, kit.session.state().changes().analysed());
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertEquals(Set.of(SessionKit.A), kit.session.state().changes().edited());

        kit.session.editorChanged(SessionKit.A, MORE, false);
        kit.save(SessionKit.A, MORE);
        kit.scan();
        assertEquals("a saved one stays", Set.of(SessionKit.A), kit.session.state().changes().edited());
    }

    /** Makes git fail from now on, as when its folder is damaged. */
    private void loseGit() throws IOException
    {
        Files.move(kit.repository.root().resolve(".git"), kit.folder.resolve("lost"));
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals(LocalChanges.Problem.NO_REPOSITORY, kit.session.state().changes().problem());
    }

    private Set<String> edited()
    {
        return kit.session.state().changes().edited();
    }

    /** Writes new modules at once, as an update from the infobase does. */
    private Set<String> writeMany(int count) throws IOException
    {
        Set<String> paths = new TreeSet<>();
        for (int i = 0; i < count; i++)
        {
            String path = "src/CommonModules/Many" + i + "/Module.bsl";
            kit.repository.write(path, "MARK();\n");
            paths.add(path);
        }
        kit.session.filesChanged(new FileChanges(paths, Set.of(), Map.of(), true));
        kit.scheduler.run();
        return paths;
    }

    @Test
    public void withoutGitADeletedModuleLosesItsIssues() throws Exception
    {
        kit.activate();
        loseGit();
        kit.save(SessionKit.A, MORE);
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
        Files.delete(kit.repository.root().resolve(SessionKit.A));
        kit.session.filesChanged(FileChanges.deleted(SessionKit.A));
        kit.scan();
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(0, kit.session.state().changes().modules());
        assertEquals("its issues are gone with it", Set.of(SessionKit.A), edited());
    }

    @Test
    public void aSavedTextThatCannotBeReadLeavesNoResult() throws Exception
    {
        kit.activate();
        for (boolean git : new boolean[] { true, false })
        {
            if (!git)
            {
                loseGit();
            }
            kit.host.unreadable.clear();
            kit.save(SessionKit.C, "// nothing " + git + "\n");
            kit.scan();
            assertEquals(LiveState.COMPLETE, kit.file(SessionKit.C).liveState());
            assertEquals(Set.of(SessionKit.C), kit.session.state().changes().chosen());

            kit.host.unreadable.add(SessionKit.C);
            kit.save(SessionKit.C, MORE + "// " + git + "\n");
            kit.scan();
            assertNull("the result belongs to another text", kit.file(SessionKit.C));
            assertEquals(Set.of(SessionKit.C), kit.session.state().changes().skipped());
            assertEquals(Set.of(), kit.session.state().changes().chosen());
        }

        kit.host.unreadable.clear();
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals("tried again", LiveState.COMPLETE, kit.file(SessionKit.C).liveState());
        assertTrue(liveIssues(SessionKit.C).contains("live@4"));
        assertEquals(Set.of(SessionKit.C), kit.session.state().changes().chosen());
    }

    @Test
    public void aSaveKeepsTheResultUntilTheNewTextIsRead() throws Exception
    {
        kit.activate();
        kit.save(SessionKit.C, "// nothing\n");
        kit.scan();
        LiveState[] seen = new LiveState[1];
        kit.host.afterText.set(() -> seen[0] = kit.file(SessionKit.C).liveState());
        kit.save(SessionKit.C, "// nothing\n");
        assertEquals(LiveState.COMPLETE, seen[0]);
        assertEquals(LiveState.COMPLETE, kit.file(SessionKit.C).liveState());
    }

    @Test
    public void aModuleGitToldOfIsKnownToBeDeletedAtOnce() throws Exception
    {
        kit.activate();
        kit.save(SessionKit.A, MORE);
        kit.scan();
        Files.delete(kit.repository.root().resolve(SessionKit.A));
        kit.session.filesChanged(FileChanges.deleted(SessionKit.A));
        kit.scheduler.run();
        assertEquals("not a module that cannot be read", Set.of(), kit.session.state().changes().skipped());
        assertEquals(List.of(), kit.shown(SessionKit.A));

        kit.scan();
        kit.save(SessionKit.A, MORE);
        assertEquals("and to be back", Set.of(SessionKit.A), kit.session.state().changes().chosen());
        assertEquals(List.of("live@4"), liveIssues(SessionKit.A));
    }

    @Test
    public void aModuleCreatedAgainShowsNothingOfTheDeletedOne() throws Exception
    {
        kit.activate();
        loseGit();
        kit.save(SessionKit.A, MORE);
        assertEquals(List.of("live@4"), liveIssues(SessionKit.A));
        Files.delete(kit.repository.root().resolve(SessionKit.A));
        kit.session.filesChanged(FileChanges.deleted(SessionKit.A));
        kit.scheduler.run();

        kit.save(SessionKit.A, "PARSE\n" + MORE);
        assertEquals(LiveState.FAILED, kit.file(SessionKit.A).liveState());
        assertEquals(List.of(), liveIssues(SessionKit.A));
    }

    @Test
    public void withoutGitAMovedModuleKeepsItsIssues() throws Exception
    {
        kit.activate();
        loseGit();
        String moved = "src/CommonModules/Moved/Module.bsl";
        kit.repository.write(moved, SessionKit.TEXT);
        Files.delete(kit.repository.root().resolve(SessionKit.A));
        kit.session.filesChanged(new FileChanges(Set.of(), Set.of(), Map.of(moved, SessionKit.A), true));
        kit.scan();
        assertEquals(List.of("a2@2"), kit.shown(moved));
        assertEquals(List.of(), kit.shown(SessionKit.A));
        assertEquals(Set.of(moved), edited());
    }

    private void move(String from, String to) throws IOException
    {
        kit.repository.write(to, Files.readString(kit.repository.root().resolve(from)));
        Files.delete(kit.repository.root().resolve(from));
        kit.session.filesChanged(new FileChanges(Set.of(), Set.of(), Map.of(to, from), true));
        kit.scheduler.run();
    }

    @Test
    public void aModuleMovedOutOfTheSourcesIsDeletedAndOneMovedIntoThemIsNew() throws Exception
    {
        kit.activate();
        for (String module : List.of(SessionKit.A, SessionKit.B))
        {
            if (module.equals(SessionKit.B))
            {
                loseGit();
            }
            String archived = "archive/" + module;
            kit.session.editorChanged(module, SessionKit.TEXT, false);
            move(module, archived);
            kit.session.editorClosed(module);
            kit.scheduler.run();
            assertEquals("at once", List.of(), kit.shown(module));
            kit.scan();
            assertEquals("and after git was asked", List.of(), kit.shown(module));
            assertEquals(Set.of(), kit.session.state().changes().chosen());

            String back = module.replace("/Module.bsl", "New/Module.bsl");
            move(archived, back);
            assertEquals(Set.of(back), kit.session.state().changes().chosen());
            assertEquals(LiveState.COMPLETE, kit.file(back).liveState());
            assertEquals("still deleted", List.of(), kit.shown(module));
            kit.scan();
        }
    }

    @Test
    public void aModuleMovedBeforeItsFirstEditKeepsItsIssuesWhenGitFails() throws Exception
    {
        kit.activate();
        String moved = "src/CommonModules/Moved/Module.bsl";
        kit.repository.write(moved, SessionKit.TEXT);
        Files.delete(kit.repository.root().resolve(SessionKit.A));
        kit.session.filesChanged(new FileChanges(Set.of(), Set.of(), Map.of(moved, SessionKit.A), true));
        kit.scan();
        kit.session.editorChanged(moved, SessionKit.TEXT, false);
        kit.edit(moved, MORE);
        kit.session.editorChanged(moved, MORE, false);
        kit.save(moved, MORE);
        loseGit();
        assertEquals(Set.of(moved), edited());
        assertEquals(List.of("a2@2", "live@4"), kit.shown(moved));
    }

    @Test
    public void withoutGitAnyNumberOfModulesIsShownAndTheRestIsCounted() throws Exception
    {
        kit.create(kit.scheduler, 2);
        kit.activate();
        loseGit();
        Set<String> paths = writeMany(25);
        kit.scan();
        assertEquals(paths, edited());
        assertEquals(2, kit.session.state().changes().analysed());
        assertEquals(23, kit.session.state().changes().leftOut());
    }

    @Test
    public void modulesSavedWhileGitWorkedAreKnownWhenItFails() throws Exception
    {
        kit.activate();
        kit.session.editorChanged(SessionKit.A, SessionKit.TEXT, false);
        kit.edit(SessionKit.A, MORE);
        kit.session.editorChanged(SessionKit.A, MORE, false);
        kit.save(SessionKit.A, MORE);
        kit.scan();
        writeMany(25);
        kit.scan();
        assertEquals("git tells them", 26, kit.session.state().changes().modules());
        loseGit();
        assertEquals("not those of the update", Set.of(SessionKit.A), edited());
        kit.scan();
        assertEquals(Set.of(SessionKit.A), edited());
    }

    @Test
    public void anUpdateFromTheInfobaseDoesNotDisplaceWhatTheUserSaved() throws Exception
    {
        kit.create(kit.scheduler, 2);
        kit.activate();
        loseGit();
        kit.session.editorChanged(SessionKit.A, SessionKit.TEXT, false);
        kit.edit(SessionKit.A, MORE);
        kit.session.editorChanged(SessionKit.A, MORE, false);
        kit.save(SessionKit.A, MORE);
        kit.session.editorClosed(SessionKit.A);
        writeMany(25);
        kit.scan();
        ChangesState changes = kit.session.state().changes();
        assertEquals(26, changes.modules());
        assertTrue(changes.chosen().contains(SessionKit.A));
        assertEquals(LiveState.COMPLETE, kit.file(SessionKit.A).liveState());
    }

    @Test
    public void droppedChangesAreNotEdits() throws Exception
    {
        kit.activate();
        kit.session.editorChanged(SessionKit.A, SessionKit.TEXT, false);
        kit.edit(SessionKit.A, MORE);
        kit.session.editorChanged(SessionKit.A, SessionKit.TEXT, false);
        loseGit();
        assertEquals(Set.of(), edited());
    }

    @Test
    public void aCrashIsShownAndTheNextModuleGoesOn() throws Exception
    {
        kit.engines.answering = false;
        kit.repository.write(SessionKit.A, MORE);
        kit.repository.write(SessionKit.B, MORE);
        kit.activate();
        FakeAnalyzer engine = kit.engines.last();
        Request fatal = engine.open().get(0);
        engine.answering = true;

        engine.ready = false;
        engine.tell(LiveEngineState.STARTING, CRASH);
        engine.finish(fatal, Status.ENGINE_FAILED, List.of(), CRASH);
        kit.scheduler.run();
        assertEquals(EngineStatus.Kind.PREPARING, kit.session.state().engine().kind());
        assertEquals(LiveFailure.Reason.CRASHED, kit.session.state().engine().failure().reason());

        engine.tell(LiveEngineState.READY, null);
        kit.scheduler.run();
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertEquals("the text that crashed the engine is not repeated", 1,
            engine.requests.stream().filter(request -> request.module().equals(fatal.module())
                && request.text().equals(fatal.text())).count());
        assertEquals(LiveState.COMPLETE, kit.file(SessionKit.B).liveState());
        assertEquals("the same engine", 1, kit.engines.engines.size());
    }

    @Test
    public void aFailedEngineIsTriedAgainOnRequest() throws Exception
    {
        kit.engines.ready = false;
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        kit.engines.last().tell(LiveEngineState.FAILED, CRASH);
        kit.scheduler.run();

        EngineStatus status = kit.session.state().engine();
        assertEquals(EngineStatus.Kind.FAILED, status.kind());
        assertEquals(Problem.ENGINE, status.problem());
        assertEquals(LiveState.FAILED, kit.file(SessionKit.A).liveState());
        assertEquals("the server's issues are there", List.of("a2@2"), kit.shown(SessionKit.A));
        kit.edit(SessionKit.B, MORE);
        assertEquals("not by itself", 1, kit.engines.engines.size());

        kit.engines.ready = true;
        kit.session.retryLive();
        kit.scheduler.run();
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
        assertEquals(1, kit.engines.running());
    }

    @Test
    public void anEngineThatWasNotReadyIsAskedAgain() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        FakeAnalyzer engine = kit.engines.last();
        int asked = engine.requests.size();
        engine.answering = false;

        engine.tell(LiveEngineState.STARTING, null);
        kit.scheduler.run();
        assertEquals(EngineStatus.Kind.PREPARING, kit.session.state().engine().kind());
        assertTrue("the results are doubtful", kit.file(SessionKit.A).stale());
        assertEquals(asked, engine.requests.size());

        engine.answering = true;
        engine.tell(LiveEngineState.READY, null);
        kit.scheduler.run();
        assertEquals("both texts", 2 * asked, engine.requests.size());
        assertFalse(kit.file(SessionKit.A).stale());
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
    }

    @Test
    public void anIdleEngineIsWokenByTheNextText()
    {
        kit.activate();
        kit.edit(SessionKit.A, MORE);
        FakeAnalyzer engine = kit.engines.last();
        engine.tell(LiveEngineState.STOPPING, null);
        engine.tell(LiveEngineState.STOPPED, null);
        kit.scheduler.run();
        assertEquals("ready for the user", EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertEquals(1, engine.starts);

        kit.edit(SessionKit.A, MORE + "MARK(3);\n");
        assertEquals(2, engine.starts);
        assertEquals(List.of("a2@2", "live@4", "live@5"), kit.shown(SessionKit.A));
    }

    /** The engine of the tests has no file, as one that was deleted after its start. */
    @Test
    public void anEngineWhoseFileIsGoneIsPreparedAgainOnce()
    {
        kit.activate();
        kit.edit(SessionKit.A, MORE);
        FakeAnalyzer deleted = kit.engines.last();
        deleted.tell(LiveEngineState.STOPPED, null);
        kit.scheduler.run();
        deleted.ready = false;
        kit.edit(SessionKit.A, MORE + "MARK(3);\n");
        deleted.tell(LiveEngineState.FAILED, NO_FILE);
        kit.scheduler.run();
        assertEquals(2, kit.engines.installations);
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertEquals(List.of("a2@2", "live@4", "live@5"), kit.shown(SessionKit.A));

        kit.engines.ready = false;
        kit.engines.last().tell(LiveEngineState.FAILED, NO_FILE);
        kit.scheduler.run();
        assertEquals("it worked meanwhile", 3, kit.engines.installations);
        kit.engines.last().tell(LiveEngineState.FAILED, NO_FILE);
        kit.scheduler.run();
        assertEquals("not for ever", 3, kit.engines.installations);
        assertEquals(EngineStatus.Kind.FAILED, kit.session.state().engine().kind());
    }

    @Test
    public void aStoppedDownloadedEngineIsInstalledAgainWhenItIsNeeded()
    {
        kit.activate();
        kit.edit(SessionKit.A, MORE);
        kit.session.stopDownloadedEngine();
        kit.scheduler.run();
        assertEquals("there is nothing to analyse", 0, kit.engines.running());
        assertEquals(1, kit.engines.installations);
        assertEquals("the results stay", List.of("a2@2", "live@4"), kit.shown(SessionKit.A));

        kit.engines.answering = false;
        kit.edit(SessionKit.A, MORE + "MARK(3);\n");
        assertEquals(1, kit.engines.running());
        assertEquals(2, kit.engines.installations);
        kit.engines.answering = true;
        kit.session.stopDownloadedEngine();
        kit.scheduler.run();
        assertEquals("the withdrawn text is asked again", List.of("a2@2", "live@4", "live@5"),
            kit.shown(SessionKit.A));
        assertEquals(3, kit.engines.installations);
        assertEquals(1, kit.engines.running());
    }

    /** The preparation may be waiting for the lock of the installation or in the middle of a download. */
    @Test
    public void aPreparationStoppedForTheDeletionIsRepeated()
    {
        kit.engines.duringMirror.set(kit.session::stopDownloadedEngine);
        kit.activate();
        kit.edit(SessionKit.A, MORE);
        assertEquals(2, kit.engines.installations);
        assertEquals("the first one was never started", 1, kit.engines.running());
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
    }

    @Test
    public void anEngineFileOfTheUserIsNotStopped()
    {
        kit.host.setExecutable(Path.of("own"));
        kit.activate();
        kit.edit(SessionKit.A, MORE);
        kit.session.stopDownloadedEngine();
        kit.scheduler.run();
        assertEquals(1, kit.engines.running());
        assertEquals(1, kit.engines.installations);
    }

    @Test
    public void anotherProfileNeedsAnotherEngine() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        FakeAnalyzer first = kit.engines.last();

        kit.session.refresh();
        kit.scheduler.run();
        assertEquals("the same profile", 1, kit.engines.engines.size());

        kit.sonar.rules.add("LineLength");
        kit.sonar.rulesUpdated = "2";
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals(2, kit.engines.engines.size());
        assertTrue(first.closed);
        assertNotEquals(first.configuration.fingerprint(), kit.engines.last().configuration.fingerprint());
        assertEquals("everything is analysed again", 2, kit.asked().size());
        assertFalse(kit.file(SessionKit.A).stale());
        assertEquals(1, kit.engines.running());
    }

    @Test
    public void newMetadataRestartTheEngineButNotOften() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        String object = "src/Catalogs/Goods/Goods.mdo";
        kit.engines.changes = new MirrorChanges(1, 0, 0);
        kit.session.filesChanged(FileChanges.written(object));
        kit.scheduler.advance(2 * EngineControl.RESTART_PAUSE);
        assertEquals("a changed property is no reason", 1, kit.engines.engines.size());

        kit.engines.changes = new MirrorChanges(1, 0, 0);
        kit.session.filesChanged(new FileChanges(Set.of("src/Catalogs/New/New.mdo"), Set.of(), Map.of(), true));
        kit.scheduler.advance(EngineControl.METADATA_PAUSE);
        assertEquals("the last start was long ago", 2, kit.engines.engines.size());
        assertEquals("the results are made again", 2, kit.asked().size());

        kit.session.filesChanged(FileChanges.written("src/CommonModules/A/A.mdo"));
        kit.scheduler.advance(EngineControl.RESTART_PAUSE / 2);
        assertEquals(2, kit.engines.engines.size());
        kit.scheduler.advance(EngineControl.RESTART_PAUSE / 2);
        assertEquals("a common module counts", 3, kit.engines.engines.size());

        kit.session.filesChanged(FileChanges.written("src/Configuration/Configuration.mdo"));
        kit.scheduler.advance(EngineControl.RESTART_PAUSE);
        assertEquals("so do the modes of the configuration", 4, kit.engines.engines.size());
        assertEquals(1, kit.engines.running());
    }

    @Test
    public void aFailedInstallationIsAStateAndIsTriedAgain() throws Exception
    {
        kit.engines.installed = false;
        kit.engines.installationFailure = new IOException("no network");
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        assertEquals(Problem.INSTALLATION, kit.session.state().engine().problem());
        assertEquals(1, kit.engines.installations);

        kit.scheduler.advance(EngineControl.INSTALL_RETRY);
        assertEquals(2, kit.engines.installations);
        kit.engines.installationFailure = null;
        kit.session.retryLive();
        kit.scheduler.run();
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
    }

    @Test
    public void aMissingEngineFileOfTheUserIsNoFailedDownload() throws Exception
    {
        kit.host.setExecutable(Path.of("own"));
        kit.engines.installationFailure = new IOException("No such file: own");
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        assertEquals(Problem.ENGINE_FILE, kit.session.state().engine().problem());
        kit.scheduler.advance(EngineControl.INSTALL_RETRY);
        assertEquals("nothing is downloaded again", 1, kit.engines.installations);

        kit.engines.installationFailure = null;
        kit.host.setExecutable(null);
        kit.session.settingsChanged();
        kit.scheduler.run();
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());

        kit.host.setExecutable(Path.of("own"));
        kit.session.settingsChanged();
        kit.scheduler.run();
        kit.engines.last().tell(LiveEngineState.FAILED, NO_FILE);
        kit.scheduler.run();
        assertEquals("deleted later", Problem.ENGINE_FILE, kit.session.state().engine().problem());
    }

    @Test
    public void theSettingSwitchesTheEngineOffAndOn() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        assertEquals(1, kit.engines.running());

        kit.host.setLive(false);
        kit.session.settingsChanged();
        kit.scheduler.run();
        assertEquals(OffReason.DISABLED, kit.session.state().engine().offReason());
        assertEquals(0, kit.engines.running());
        assertEquals("no live issues", List.of("a2@2"), kit.shown(SessionKit.A));
        assertEquals(LiveState.NOT_ANALYSED, kit.file(SessionKit.A).liveState());

        kit.host.setLive(true);
        kit.session.settingsChanged();
        kit.scheduler.run();
        assertEquals(1, kit.engines.running());
        assertEquals(List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
    }

    @Test
    public void onlyTheActiveProjectRunsAnEngine() throws Exception
    {
        try (SessionKit other = new SessionKit("other-project", kit))
        {
            kit.repository.write(SessionKit.A, MORE);
            kit.activate();
            assertEquals(1, kit.engines.running());

            other.activate();
            kit.scheduler.advance(2 * EngineSlot.SWITCH_DELAY);
            assertEquals("the other one has nothing to analyse", 1, kit.engines.running());

            other.edit(SessionKit.B, MORE);
            assertEquals(OffReason.OTHER_PROJECT, other.session.state().engine().offReason());
            kit.scheduler.advance(EngineSlot.SWITCH_DELAY);
            assertEquals(0, kit.engines.running());
            assertEquals(1, other.engines.running());
            assertEquals(List.of("b2@2", "live@4"), other.shown(SessionKit.B));
            assertEquals("the results stay", List.of("a2@2", "live@4"), kit.shown(SessionKit.A));
            assertFalse(kit.file(SessionKit.A).stale());

            kit.slot.setActive(kit.session.engineClient());
            kit.edit(SessionKit.B, MORE);
            kit.scheduler.advance(EngineSlot.SWITCH_DELAY);
            assertEquals(1, kit.engines.running());
            assertEquals(0, other.engines.running());
            assertEquals("only the new module", Set.of(MODULE_B), Set.copyOf(kit.asked()));
        }
    }

    @Test
    public void aDisposedSessionDoesNothingAnyMore() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        ProjectSession session = kit.session;
        kit.end();
        assertTrue(session.dispose().isDone());
        assertEquals(0, kit.engines.running());
        int requests = kit.sonar.http.requests().size();
        session.refresh();
        session.editorChanged(SessionKit.B, MORE, true);
        kit.scheduler.advance(24 * 60 * 60_000L);
        assertEquals(requests, kit.sonar.http.requests().size());
        assertEquals(0, kit.scheduler.timers());
        assertEquals(1, kit.engines.engines.size());
    }

    @Test
    public void aSaveWhileTheTextIsReadLeadsToOneMoreReading() throws Exception
    {
        kit.activate();
        kit.host.afterText.set(SessionKit.step(() ->
        {
            kit.repository.write(SessionKit.A, MORE + "MARK(3);\n");
            kit.session.filesChanged(FileChanges.written(SessionKit.A));
            return null;
        }));
        kit.save(SessionKit.A, MORE);
        assertEquals(List.of("a2@2", "live@4", "live@5"), kit.shown(SessionKit.A));
        assertEquals(2, kit.host.reads.get(SessionKit.A).intValue());
    }

    @Test
    public void aRenameFoundWhileTheAnalysedTextIsReadCounts() throws Exception
    {
        kit.activate();
        String moved = "src/CommonModules/Moved/Module.bsl";
        kit.repository.write(moved, SessionKit.TEXT);
        Files.delete(kit.repository.root().resolve(SessionKit.A));
        kit.host.afterSource.set(() ->
        {
            kit.session.filesChanged(new FileChanges(Set.of(moved), Set.of(SessionKit.A), Map.of(), true));
            kit.scan();
        });
        kit.session.editorChanged(moved, SessionKit.TEXT, false);
        kit.scheduler.run();
        assertEquals(1, kit.session.state().changes().modules());
        assertEquals("compared with the text at the old path", List.of("a2@2"), kit.shown(moved));
    }

    @Test
    public void anotherMergeBaseBringsOtherChangedLines() throws Exception
    {
        kit.sonar.statuses.put("/api/sources/raw", 403);
        kit.repository.write(SessionKit.A, MORE);
        String first = kit.repository.commit();
        kit.repository.write(SessionKit.A, MORE + "MARK(3);\n");
        kit.activate();
        assertEquals(List.of("live@4", "live@5"), liveIssues(SessionKit.A));

        kit.repository.remoteBranch("main", first);
        kit.session.refresh();
        kit.scheduler.run();
        assertEquals("line 4 is not the user's any more", List.of("live@5"), liveIssues(SessionKit.A));
        assertEquals(LiveState.COMPLETE, kit.file(SessionKit.A).liveState());
    }

    private List<String> liveIssues(String path)
    {
        return kit.shown(path).stream().filter(issue -> issue.startsWith("live")).toList();
    }

    @Test
    public void aModuleSavedDuringAScanStaysChanged() throws Exception
    {
        kit.activate();
        kit.save(SessionKit.A, MORE);
        kit.host.onFolder.set(() -> kit.session.filesChanged(FileChanges.written(SessionKit.B)));
        kit.scan();
        assertEquals("git may have missed it", Set.of(SessionKit.A, SessionKit.B),
            kit.session.state().changes().scope().paths());
        kit.scan();
        assertEquals("the next scan tells", Set.of(SessionKit.A), kit.session.state().changes().scope().paths());
    }

    @Test
    public void theMirrorIsRefreshedOnceAtATime() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.activate();
        int before = kit.engines.mirrorRefreshes;
        kit.engines.duringMirror.set(() ->
        {
            for (int i = 0; i < 3; i++)
            {
                changeMetadata();
            }
        });
        changeMetadata();
        assertEquals(1, kit.engines.mirrorsAtOnce);
        assertEquals("one more for all changes meanwhile", before + 2, kit.engines.mirrorRefreshes);
    }

    private void changeMetadata()
    {
        kit.session.filesChanged(FileChanges.written("src/Catalogs/Goods/Goods.mdo"));
        kit.scheduler.advance(EngineControl.METADATA_PAUSE);
    }

    @Test
    public void aCancelledPreparationEndsBeforeTheNextOneBegins() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        kit.engines.duringMirror.set(() ->
        {
            for (boolean live : new boolean[] { false, true })
            {
                kit.host.setLive(live);
                kit.session.settingsChanged();
                kit.scheduler.run();
            }
        });
        kit.activate();
        assertEquals(1, kit.engines.mirrorsAtOnce);
        assertEquals(EngineStatus.Kind.READY, kit.session.state().engine().kind());
        assertEquals(1, kit.engines.running());
    }
}
