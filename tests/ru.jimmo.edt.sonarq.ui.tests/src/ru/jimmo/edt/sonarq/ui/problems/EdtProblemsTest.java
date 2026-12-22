/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.ui.markers.IssueSamples;
import ru.jimmo.edt.sonarq.ui.markers.UnsavedFiles;
import ru.jimmo.edt.sonarq.ui.session.ManualScheduler;

/** Tests for {@link EdtProblems}, {@link ProblemProjector} and {@link SafeStore} with a store that acts like EDT's. */
public class EdtProblemsTest
{
    private static final String TEXT = "A = 1;\nB = 2;\nC = 3;\n";

    private static final long LONG = 10 * ProblemProjector.REPEAT_WINDOW;

    private final ManualScheduler scheduler = new ManualScheduler();

    private final AtomicBoolean wanted = new AtomicBoolean(true);

    private final AtomicInteger created = new AtomicInteger();

    private final UnsavedFiles unsaved = UnsavedFiles.getInstance();

    private IEclipsePreferences node;

    private IProject project;

    private FakeStore store;

    private EdtProblems problems;

    @Before
    public void setUp() throws Exception
    {
        project = ResourcesPlugin.getWorkspace().getRoot().getProject("edt-problems-test");
        project.create(null);
        project.open(null);
        node = InstanceScope.INSTANCE.getNode("edt-problems-test");
        store = new FakeStore(project);
        problems = new EdtProblems(wanted::get, new SafeStore(() ->
        {
            created.incrementAndGet();
            return store;
        }), new ProblemJournal(node), scheduler, unsaved);
    }

    @After
    public void tearDown() throws Exception
    {
        problems.close(project);
        node.removeNode();
        project.delete(true, true, null);
    }

    private IFile create(String path) throws CoreException
    {
        IFile file = project.getFile(path);
        file.create(new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8)), true, null);
        return file;
    }

    private static FileIssues issues(String path, String... keys)
    {
        MergedIssue[] merged = new MergedIssue[keys.length];
        for (int index = 0; index < keys.length; index++)
        {
            merged[index] = IssueSamples.live(keys[index], 1 + index % 3, TEXT);
        }
        return IssueSamples.file(path, TEXT, merged);
    }

    private ProblemProjector show(FileIssues... files)
    {
        ProblemProjector projector = problems.open(project);
        publish(projector, files);
        scheduler.advance(LONG);
        return projector;
    }

    private static void publish(ProblemProjector projector, FileIssues... files)
    {
        projector.issuesChanged(IssueSamples.snapshot(files), IssueSamples.snapshot(files).files().keySet());
    }

    private int own()
    {
        return store.messages(MarkerStore.MARK).size();
    }

    @Test
    public void nothingIsTouchedWhileItIsOff()
    {
        wanted.set(false);
        assertFalse(problems.isWanted());
        problems.cleanUp();
        scheduler.advance(LONG);
        assertEquals("no class of EDT is loaded", 0, created.get());
        assertEquals(0, scheduler.timers());
    }

    @Test
    public void ownWritesDoNotLeadToMoreWrites() throws Exception
    {
        create("a.bsl");
        create("b.bsl");
        show(issues("a.bsl", "x", "y"), issues("b.bsl", "z"));
        assertEquals(3, own());
        assertEquals(List.of(2), store.writes);
        assertEquals("one look before the write and one after it", 2, store.reads);
        assertEquals("nothing goes on", 0, scheduler.timers());
    }

    @Test
    public void whatEdtReplacesComesBackAndItsOwnProblemsStay() throws Exception
    {
        create("a.bsl");
        create("b.bsl");
        store.checkedByEdt("a.bsl", "edt 1");
        show(issues("a.bsl", "x"), issues("b.bsl", "z"));
        assertEquals(List.of("edt 1"), store.messages("SU1"));

        store.checkedByEdt("a.bsl", "edt 2", "edt 3");
        store.checkedByEdt("c.bsl", "edt 4");
        assertEquals(1, own());
        scheduler.advance(LONG);
        assertEquals(2, own());
        assertEquals("only the module that lost them, once for all events", List.of(2, 1), store.writes);
        assertEquals(List.of("edt 2", "edt 3", "edt 4"), store.messages("SU1"));

        problems.close(project);
        scheduler.run();
        assertEquals(0, own());
        assertEquals(List.of("edt 2", "edt 3", "edt 4"), store.messages("SU1"));
    }

    @Test
    public void aStoreThatLosesEverythingEndsTheLoop() throws Exception
    {
        create("a.bsl");
        store.forgetful = true;
        ProblemProjector projector = show(issues("a.bsl", "x"));
        assertEquals(ProblemProjector.MAX_LOST_WRITES, store.writes.size());
        assertEquals("nothing goes on", 0, scheduler.timers());

        publish(projector, issues("a.bsl", "x", "y"));
        scheduler.advance(LONG);
        assertEquals("given up", ProblemProjector.MAX_LOST_WRITES, store.writes.size());

        problems.close(project);
        store.forgetful = false;
        show(issues("a.bsl", "x"));
        assertEquals("opened again", 1, own());
    }

    @Test
    public void aModuleEdtChecksAgainAndAgainWaitsButIsNotGivenUp() throws Exception
    {
        create("a.bsl");
        show(issues("a.bsl", "x"));
        for (int check = 1; check <= 2 * ProblemProjector.MAX_REPEATS; check++)
        {
            store.checkedByEdt("a.bsl", "edt");
            scheduler.advance(ProblemProjector.EDT_PAUSE);
        }
        assertEquals("the first one and as many as the window allows", 1 + ProblemProjector.MAX_REPEATS,
            store.writes.size());
        assertEquals(0, own());
        scheduler.advance(ProblemProjector.REPEAT_WINDOW);
        assertEquals("nothing had to happen for that", 1, own());
        assertEquals(List.of("edt"), store.messages("SU1"));
        assertEquals(0, scheduler.timers());
    }

    @Test
    public void aFailedWriteDoesNotCount() throws Exception
    {
        create("a.bsl");
        store.failedWrites = 2 * ProblemProjector.MAX_LOST_WRITES;
        show(issues("a.bsl", "x"));
        assertEquals(1, own());
    }

    @Test
    public void nothingIsWrittenWhileEdtWorks() throws Exception
    {
        create("a.bsl");
        store.state = EdtProblemStore.State.BUSY;
        show(issues("a.bsl", "x"));
        store.state = EdtProblemStore.State.CLOSED;
        scheduler.advance(LONG);
        assertEquals(0, store.reads);
        assertTrue(store.writes.isEmpty());

        store.state = EdtProblemStore.State.READY;
        scheduler.advance(ProblemProjector.WAIT);
        assertEquals(1, own());
    }

    @Test
    public void unsavedModulesWaitForTheSave() throws Exception
    {
        IFile file = create("a.bsl");
        create("b.bsl");
        ProblemProjector projector = show(issues("a.bsl", "x"), issues("b.bsl", "z"));
        int reads = store.reads;

        unsaved.update(file, true);
        try
        {
            publish(projector, issues("a.bsl", "x", "y"));
            projector.issuesChanged(IssueSamples.snapshot(issues("a.bsl", "x", "y"), issues("b.bsl", "z")),
                Set.of("a.bsl"));
            store.checkedByEdt("a.bsl", "edt");
        }
        finally
        {
            scheduler.advance(LONG);
            assertEquals("nothing of the edited module", 0,
                store.read(project).getOrDefault("a.bsl", List.of()).size());
            unsaved.update(file, false);
        }
        scheduler.advance(LONG);
        assertEquals(3, own());
        assertTrue(store.reads > reads);
        assertEquals(List.of("edt"), store.messages("SU1"));
    }

    @Test
    public void typingDoesNotAskEdt() throws Exception
    {
        IFile file = create("a.bsl");
        ProblemProjector projector = show(issues("a.bsl", "x"));
        int calls = store.calls;
        unsaved.update(file, true);
        try
        {
            publish(projector, issues("a.bsl", "x", "y"));
            scheduler.advance(LONG);
            assertEquals(calls, store.calls);
        }
        finally
        {
            unsaved.update(file, false);
        }
    }

    @Test
    public void anEditedModuleDoesNotHoldUpTheOthers() throws Exception
    {
        IFile file = create("a.bsl");
        create("b.bsl");
        show(issues("a.bsl", "x"), issues("b.bsl", "z"));
        unsaved.update(file, true);
        try
        {
            store.checkedByEdt("a.bsl", "edt 1");
            store.checkedByEdt("b.bsl", "edt 2");
            int reads = store.reads;
            scheduler.advance(LONG);
            assertEquals("b.bsl only", Set.of("b.bsl"), store.read(project).keySet());
            assertEquals("one look for both events, one after the write, one of the test", reads + 3, store.reads);
        }
        finally
        {
            unsaved.update(file, false);
        }
        scheduler.advance(LONG);
        assertEquals(2, own());
        assertEquals(List.of("edt 1", "edt 2"), store.messages("SU1"));
    }

    @Test
    public void aModuleEditedDuringAStepIsNotWritten() throws Exception
    {
        IFile file = create("a.bsl");
        create("b.bsl");
        store.beforeWrite = () -> unsaved.update(file, true);
        try
        {
            show(issues("a.bsl", "x"), issues("b.bsl", "z"));
            assertEquals(Set.of("b.bsl"), store.read(project).keySet());
        }
        finally
        {
            unsaved.update(file, false);
        }
        scheduler.advance(LONG);
        assertEquals(2, own());
    }

    @Test
    public void aModuleSavedDuringAStepIsPreparedAgain() throws Exception
    {
        IFile file = create("a.bsl");
        AtomicInteger saves = new AtomicInteger();
        store.beforeWrite = () ->
        {
            try
            {
                String text = "// new\n" + TEXT;
                file.setContents(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), true, false, null);
                saves.incrementAndGet();
            }
            catch (CoreException e)
            {
                throw new IllegalStateException(e);
            }
        };
        show(issues("a.bsl", "x"));
        assertEquals(1, saves.get());
        assertEquals("the issues belong to the text before", 0, own());
        assertTrue(store.writes.isEmpty());
    }

    @Test
    public void issuesReplacedDuringAStepAreNotWritten() throws Exception
    {
        create("a.bsl");
        ProblemProjector projector = problems.open(project);
        store.beforeWrite = () -> publish(projector, issues("a.bsl", "new", "newer"));
        publish(projector, issues("a.bsl", "old"));
        scheduler.advance(LONG);
        assertEquals("one write, with the newer issues", List.of(1), store.writes);
        assertEquals(2, own());
        assertTrue(store.messages(MarkerStore.MARK).stream().noneMatch(message -> message.contains("old")));
    }

    @Test
    public void issuesThatAreGoneAreRemoved() throws Exception
    {
        create("a.bsl");
        create("b.bsl");
        ProblemProjector projector = show(issues("a.bsl", "x"), issues("b.bsl", "z"));
        projector.issuesChanged(IssueSamples.snapshot(issues("b.bsl", "z")), Set.of("a.bsl"));
        scheduler.advance(LONG);
        assertEquals(1, own());
        projector.issuesChanged(IssueSamples.snapshot(), Set.of("b.bsl"));
        scheduler.advance(LONG);
        assertEquals("the project was unbound", 0, own());
    }

    @Test
    public void manyProblemsAreWrittenInBatches() throws Exception
    {
        String[] keys = new String[ProblemProjector.BATCH_SIZE / 2];
        for (int index = 0; index < keys.length; index++)
        {
            keys[index] = "k" + index;
        }
        FileIssues[] files = new FileIssues[5];
        for (int index = 0; index < files.length; index++)
        {
            create(index + ".bsl");
            files[index] = issues(index + ".bsl", keys);
        }
        show(files);
        assertEquals(List.of(2, 2, 1), store.writes);
        assertEquals(files.length * keys.length, own());
    }

    @Test
    public void aFailureIsTriedAgain() throws Exception
    {
        create("a.bsl");
        store.failure = new IllegalStateException("EDT is starting");
        show(issues("a.bsl", "x"));
        store.failure = null;
        scheduler.advance(LONG);
        assertEquals(1, own());
    }

    @Test
    public void switchingOffRemovesEverythingAlsoWhileEdtWorks() throws Exception
    {
        create("a.bsl");
        show(issues("a.bsl", "x"));
        assertEquals(1, store.listeners.size());
        store.state = EdtProblemStore.State.BUSY;
        problems.close(project);
        scheduler.advance(LONG);
        assertEquals(0, own());
        assertTrue(store.listeners.isEmpty());
        assertEquals(0, scheduler.timers());
        assertEquals("nothing to look for at the next start", 0, node.keys().length);

        store.state = EdtProblemStore.State.READY;
        show(issues("a.bsl", "x"));
        assertEquals("on again", 1, own());
    }

    @Test
    public void theNextStartRemovesLeftovers() throws Exception
    {
        create("a.bsl");
        show(issues("a.bsl", "x"));
        store.checkedByEdt("b.bsl", "edt");
        scheduler.advance(LONG);
        // EDT was killed: another start knows only what was stored.
        store.listeners.clear();
        wanted.set(false);
        EdtProblems next = new EdtProblems(wanted::get, new SafeStore(() -> store), new ProblemJournal(node),
            scheduler, unsaved);
        store.state = EdtProblemStore.State.CLOSED;
        next.cleanUp();
        scheduler.advance(EdtProblems.CLEANUP_PAUSE);
        assertEquals(1, own());
        store.state = EdtProblemStore.State.READY;
        scheduler.advance(EdtProblems.CLEANUP_PAUSE);
        assertEquals(0, own());
        assertEquals(List.of("edt"), store.messages("SU1"));
        assertEquals(0, node.keys().length);
    }

    @Test
    public void theEndOfEdtDoesNotWaitForever() throws Exception
    {
        create("a.bsl");
        show(issues("a.bsl", "x"));
        problems.closeAll(Duration.ofMillis(1));
        assertEquals("the threads were too slow", 1, own());
        assertEquals(1, node.keys().length);
        scheduler.run();
        assertEquals(0, own());
    }

    @Test
    public void anUnknownVersionOfEdtSwitchesItOff() throws Exception
    {
        AtomicInteger tries = new AtomicInteger();
        SafeStore missing = new SafeStore(() ->
        {
            tries.incrementAndGet();
            throw new NoClassDefFoundError("com/_1c/g5/v8/dt/validation/marker/Marker");
        });
        EdtProblems refused = new EdtProblems(wanted::get, missing, new ProblemJournal(node), scheduler, unsaved);
        assertFalse(refused.isWanted());
        assertFalse(refused.isWanted());
        assertEquals("not tried again", 1, tries.get());
        assertEquals(EdtProblemStore.State.UNSUPPORTED, missing.state(project));
    }

    @Test
    public void aMethodMissingLaterEndsTheWork() throws Exception
    {
        create("a.bsl");
        EdtProblemStore changed = new FakeStore(project)
        {
            @Override
            public Map<String, List<EdtProblem>> read(IProject where)
            {
                throw new NoSuchMethodError("read");
            }
        };
        EdtProblems broken =
            new EdtProblems(wanted::get, new SafeStore(() -> changed), new ProblemJournal(node), scheduler, unsaved);
        assertTrue(broken.isWanted());
        broken.open(project).issuesChanged(IssueSamples.snapshot(issues("a.bsl", "x")), Set.of("a.bsl"));
        scheduler.advance(LONG);
        assertFalse(broken.isWanted());
        assertEquals(0, scheduler.timers());
        assertTrue("EDT keeps nothing of the plug-in", ((FakeStore)changed).listeners.isEmpty());
        broken.close(project);
    }

    @Test
    public void aRemovalThisVersionCannotDoIsNotForgotten() throws Exception
    {
        ProblemJournal journal = new ProblemJournal(node);
        journal.add(project);
        SafeStore safe = new SafeStore(() -> new FakeStore(project)
        {
            @Override
            public void removeAll(IProject where)
            {
                throw new NoSuchMethodError("removeAll");
            }
        });
        assertFalse(EdtProblems.removeFrom(project, safe, journal));
        assertTrue(journal.contains(project));
    }

    @Test
    public void aListenerIsRemovedLaterWhenEdtRefusesAtTheFailure() throws Exception
    {
        FakeStore refusing = new FakeStore(project)
        {
            @Override
            public Map<String, List<EdtProblem>> read(IProject where)
            {
                failure = new IllegalStateException("EDT is busy");
                throw new NoSuchMethodError("read");
            }
        };
        SafeStore safe = new SafeStore(() -> refusing);
        Consumer<IProject> listener = where ->
        {
        };
        safe.addListener(listener);
        safe.read(project);
        assertFalse(safe.isSupported());
        assertEquals("EDT has refused", 1, refusing.listeners.size());
        refusing.failure = null;
        safe.removeListener(listener);
        assertTrue(refusing.listeners.isEmpty());
    }
}
