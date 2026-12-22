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
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.live.FakeServer;
import ru.jimmo.edt.sonarq.core.live.LiveConfiguration;
import ru.jimmo.edt.sonarq.core.live.LiveEngine;
import ru.jimmo.edt.sonarq.core.live.LiveEngineSettings;
import ru.jimmo.edt.sonarq.core.live.LiveTimings;
import ru.jimmo.edt.sonarq.core.live.MirrorWorkspace;
import ru.jimmo.edt.sonarq.core.localanalysis.DownloadProgress;
import ru.jimmo.edt.sonarq.ui.session.FakeSonar.Issue;

/** Tests a {@link ProjectSession} with real threads and with a real {@link LiveEngine} on a fake language server. */
public class SessionLifecycleTest
{
    private static final Duration BUDGET = Duration.ofSeconds(10);

    private static final String MORE = SessionKit.TEXT + "MARK(2);\n";

    private SessionThreads threads = new SessionThreads();

    private SessionKit kit;

    private FakeServer server;

    @Before
    public void setUp() throws Exception
    {
        kit = new SessionKit();
        server = new FakeServer(kit.folder);
    }

    @After
    public void tearDown() throws Exception
    {
        kit.sonar.beforeIssues = () ->
        {
        };
        kit.session.dispose().get(BUDGET.toSeconds(), TimeUnit.SECONDS);
        assertTrue("all threads end", threads.close(BUDGET));
        assertFalse(server.anyAlive());
        kit.close();
        assertEquals(List.of(), sessionThreads());
    }

    private static List<String> sessionThreads()
    {
        return Thread.getAllStackTraces().keySet().stream().filter(Thread::isAlive).map(Thread::getName)
            .filter(name -> name.startsWith("sonarq-")).toList();
    }

    /** Uses real threads from now on, and real engines when a mode of the fake server is given. */
    private void create(String mode)
    {
        EngineSlot slot = new EngineSlot(threads);
        kit.session = new ProjectSession(kit.host, mode != null ? new RealEngines(mode) : kit.engines, slot, threads);
        kit.session.activate();
        slot.setActive(kit.session.engineClient());
    }

    private static void await(String what, BooleanSupplier condition) throws InterruptedException
    {
        FakeServer.await(what, condition);
    }

    private boolean isLoaded()
    {
        return kit.session.state().list().kind() == ListState.Kind.LOADED;
    }

    private boolean isReady()
    {
        return kit.session.state().engine().kind() == EngineStatus.Kind.READY;
    }

    @Test
    public void anotherBranchCancelsTheRunningLoad() throws Exception
    {
        kit.sonar.branches.add("other");
        kit.sonar.put("other", new Issue("o3", SessionKit.A, 3));
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        kit.sonar.beforeIssues = () ->
        {
            if (first.getAndSet(false))
            {
                loading.countDown();
                hold(release);
            }
        };
        List<String> branches = new CopyOnWriteArrayList<>();
        create(null);
        kit.session.addListener((state, issues) ->
        {
            if (issues.baseline().isLoaded())
            {
                branches.add(issues.baseline().source());
            }
        });
        assertTrue(loading.await(20, TimeUnit.SECONDS));

        kit.repository.branch("other");
        kit.session.headMayHaveChanged();
        await("the list of the other branch", this::isLoaded);
        release.countDown();

        assertEquals(List.of("o3@3"), kit.shown(SessionKit.A));
        assertEquals("the first list never came", List.of("other"), branches.stream().distinct().toList());
    }

    private static void hold(CountDownLatch latch)
    {
        try
        {
            latch.await(60, TimeUnit.SECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    public void endsWhileTheServerIsSilent() throws Exception
    {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        kit.sonar.beforeIssues = () ->
        {
            loading.countDown();
            hold(release);
        };
        create(null);
        assertTrue(loading.await(20, TimeUnit.SECONDS));
        endInTime();
        assertTrue("the request is given up too", threads.close(Duration.ofSeconds(3)));
        release.countDown();
    }

    private void endInTime() throws Exception
    {
        long start = System.nanoTime();
        kit.session.dispose().get(BUDGET.toSeconds(), TimeUnit.SECONDS);
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5));
    }

    @Test
    public void endsBeforeAnythingWasRead() throws Exception
    {
        create(null);
        endInTime();
    }

    @Test
    public void endsWhileTheEngineIsInstalled() throws Exception
    {
        CountDownLatch installing = new CountDownLatch(1);
        kit.repository.write(SessionKit.A, MORE);
        EngineSlot slot = new EngineSlot(threads);
        kit.session = new ProjectSession(kit.host, new RealEngines("normal")
        {
            @Override
            public boolean isInstalled(SessionSettings settings)
            {
                return false;
            }

            @Override
            public Path install(SessionSettings settings, IProgressMonitor monitor) throws IOException
            {
                installing.countDown();
                ((DownloadProgress)monitor).downloaded(100, 100);
                while (!monitor.isCanceled())
                {
                    pause();
                }
                throw new OperationCanceledException();
            }
        }, slot, threads);
        kit.session.activate();
        slot.setActive(kit.session.engineClient());
        assertTrue(installing.await(30, TimeUnit.SECONDS));
        await("the state with the progress", () ->
            kit.session.state().engine().kind() == EngineStatus.Kind.INSTALLING
            && kit.session.state().engine().downloadSize() == 100);
        endInTime();
        assertTrue(server.pids().isEmpty());
    }

    private static void pause()
    {
        try
        {
            Thread.sleep(10);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    public void endsWhileTheEngineIsStarting() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        create("endless");
        await("the process", () -> server.count("initialized") > 0);
        assertEquals(EngineStatus.Kind.PREPARING, kit.session.state().engine().kind());
        endInTime();
        await("the end of the process", () -> !server.anyAlive());
    }

    @Test
    public void analysesWithARealEngineAndEndsIt() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        create("normal");
        await("the result", () -> kit.file(SessionKit.A) != null && isReady()
            && kit.shown(SessionKit.A).contains("live@4"));
        assertTrue(kit.shown(SessionKit.A).contains("a2@2"));
        endInTime();
        await("the end of the process", () -> !server.anyAlive());
    }

    @Test
    public void aCrashedEngineComesBack() throws Exception
    {
        kit.repository.write(SessionKit.A, "CRASH\n");
        kit.repository.write(SessionKit.B, MORE);
        create("normal");
        await("the result of the other module", () -> kit.file(SessionKit.B) != null && isReady()
            && kit.shown(SessionKit.B).contains("live@4"));
        assertTrue("the first process ended", server.pids().size() > 1);
    }

    @Test
    public void anEngineThatReadsTheWorkspaceLateIsAskedAgain() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE + "LATE\n");
        create("late");
        await("the result made after the workspace was read", () -> kit.file(SessionKit.A) != null && isReady()
            && kit.shown(SessionKit.A).contains("live@4"));
        assertTrue(server.count("populated") > 0);
    }

    @Test
    public void theProcessEndsAlsoWithoutTheThreadsOfTheSessions() throws Exception
    {
        kit.repository.write(SessionKit.A, MORE);
        EngineRegistry engines = new EngineRegistry(new RealEngines("normal"));
        EngineSlot slot = new EngineSlot(threads);
        kit.session = new ProjectSession(kit.host, engines, slot, threads);
        kit.session.activate();
        slot.setActive(kit.session.engineClient());
        await("the engine", this::isReady);

        threads.close(BUDGET);
        kit.session.dispose();
        assertTrue("nobody can end it in the background", server.anyAlive());
        engines.closeAll(Duration.ofMillis(500));
        await("the end of the process", () -> !server.anyAlive());

        await("the end of the threads", () -> sessionThreads().isEmpty());
        // For the end of the test.
        threads = new SessionThreads();
        kit.session = new ProjectSession(kit.host, kit.engines, new EngineSlot(threads), threads);
    }

    /** Runs {@link LiveEngine} with the fake language server and a real mirror. */
    private class RealEngines implements EngineHost
    {
        private final String mode;

        RealEngines(String mode)
        {
            this.mode = mode;
        }

        @Override
        public boolean isInstalled(SessionSettings settings)
        {
            return true;
        }

        @Override
        public Path install(SessionSettings settings, IProgressMonitor monitor) throws IOException
        {
            return Path.of("java");
        }

        @Override
        public Mirror refreshMirror(String project, Path source, BooleanSupplier cancelled) throws IOException
        {
            MirrorWorkspace mirror = new MirrorWorkspace(source, kit.folder.resolve("mirror"));
            return new Mirror(mirror.root(), mirror.refresh(cancelled));
        }

        @Override
        public LiveAnalyzer create(Path executable, Path mirrorRoot, LiveConfiguration configuration)
            throws IOException
        {
            Duration pause = Duration.ofMillis(50);
            LiveTimings timings = new LiveTimings(Duration.ofSeconds(60), Duration.ofSeconds(60), pause,
                Duration.ofMillis(700), Duration.ofSeconds(60), List.of(pause, pause), Duration.ofHours(1));
            return LiveAnalyzer.of(new LiveEngine(new LiveEngineSettings(server.command(mode), mirrorRoot,
                configuration, configuration.write(kit.folder.resolve("configuration")), 256, timings)));
        }
    }
}
