/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Tests {@link LiveEngine} with {@link FakeLanguageServer} in a real child process. */
public class LiveEngineTest
{
    private static final long TIMEOUT = 90_000L;
    private static final String MODULE = "CommonModules/Общий/Module.bsl";
    private static final String MAGIC = "bsl-language-server:MagicNumber";
    private static final String LENGTH = "bsl-language-server:LineLength";
    private static final Duration LONG = Duration.ofSeconds(60);
    private static final Duration STOP = Duration.ofSeconds(10);

    private Path folder;
    private Path mirror;
    private FakeServer server;
    private LiveEngine engine;
    private final List<LiveEngineState> states = new CopyOnWriteArrayList<>();

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("sonarq-live").toRealPath();
        mirror = Files.createDirectories(folder.resolve("mirror"));
        server = new FakeServer(folder);
    }

    @After
    public void tearDown() throws InterruptedException
    {
        if (engine != null)
        {
            engine.close();
            FakeServer.await("the end of all processes", () -> !server.anyAlive());
        }
        TempDirectories.delete(folder);
    }

    private static LiveTimings timings(Duration start, Duration request, Duration idle)
    {
        Duration pause = Duration.ofMillis(50);
        return new LiveTimings(start, request, Duration.ofMillis(50), Duration.ofMillis(700), idle,
            List.of(pause, pause), Duration.ofHours(1));
    }

    private LiveEngine create(String mode) throws IOException
    {
        return create(mode, timings(LONG, LONG, LONG), 256);
    }

    private LiveEngine create(String mode, LiveTimings timings, int heapMb) throws IOException
    {
        LiveConfiguration configuration = LiveConfiguration.of("{}", Map.of(MAGIC, SonarSeverity.BLOCKER),
            Set.of(MAGIC, LENGTH), Set.of(), Set.of("bsl-language-server:MissingCommonModuleMethod",
                "bsl-language-server:ParseError"));
        engine = new LiveEngine(new LiveEngineSettings(server.command(mode), mirror, configuration,
            configuration.write(folder.resolve("configuration")), heapMb, timings));
        engine.addListener((state, failure) -> states.add(state));
        return engine;
    }

    private void awaitState(LiveEngineState state) throws InterruptedException
    {
        FakeServer.await(state + ", failure: " + engine.failure(), () -> engine.state() == state);
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception
    {
        return future.get(60, TimeUnit.SECONDS);
    }

    private static long engineThreads()
    {
        return Thread.getAllStackTraces().keySet().stream()
            .filter(thread -> thread.getName().startsWith("sonarq-lsp-")
                || thread.getName().equals("sonarq-live-engine"))
            .count();
    }

    @Test(timeout = TIMEOUT)
    public void analysesTextAndStopsWithoutLeftovers() throws Exception
    {
        create("child").start();
        LiveResult result = get(engine.analyze(MODULE, "первая \"строка\"\n MARK и LONG\nMISSING"));

        assertEquals(LiveResult.Status.COMPLETE, result.status());
        LiveRange range = new LiveRange(1, 1, 1, 5);
        assertEquals(List.of(new LiveDiagnostic(MAGIC, SonarSeverity.BLOCKER, "Сообщение", range),
            new LiveDiagnostic(LENGTH, SonarSeverity.MINOR, "Сообщение", range)), result.diagnostics());
        assertEquals(Set.of(MAGIC, LENGTH), result.evaluatedRules());
        assertEquals("9.9", result.engineVersion());
        assertEquals(32, result.configurationFingerprint().length());
        assertEquals(LiveEngineState.READY, engine.state());

        engine.stop(STOP);
        assertEquals(LiveEngineState.STOPPED, engine.state());
        assertEquals(2, server.pids().size());
        FakeServer.await("the end of the process and its child", () -> !server.anyAlive());
        FakeServer.await("the end of the threads", () -> engineThreads() == 0L);
        assertEquals("asked to end first", 1L, server.count("shutdown"));
        FakeServer.await("all notifications", () -> states.equals(List.of(LiveEngineState.STARTING,
            LiveEngineState.READY, LiveEngineState.STOPPING, LiveEngineState.STOPPED)));
    }

    @Test(timeout = TIMEOUT)
    public void passesConfigurationAndLimitsToTheServer() throws Exception
    {
        create("normal").start();
        awaitState(LiveEngineState.READY);

        List<String> log = server.log();
        String file = log.stream().filter(line -> line.startsWith("configuration ")).findFirst().orElseThrow()
            .substring("configuration ".length());
        assertEquals(".bsl-language-server.json", Path.of(file).getFileName().toString());
        assertTrue(log.contains("folder " + Path.of(file).getParent()));
        assertTrue(log.stream().anyMatch(line -> line.startsWith("args ") && line.endsWith("lsp -c " + file)));
        assertTrue(log.stream().anyMatch(
            line -> line.startsWith("options ") && line.endsWith("-Xmx256m -XX:+ExitOnOutOfMemoryError")));
    }

    @Test(timeout = TIMEOUT)
    public void waitsForTheWorkspaceToBeRead() throws Exception
    {
        create("slow").start();
        LiveResult result = get(engine.analyze(MODULE, "MARK"));

        assertEquals(LiveResult.Status.COMPLETE, result.status());
        List<String> log = server.log();
        assertTrue(log.indexOf("populated") >= 0);
        assertTrue(log.indexOf("populated") < log.indexOf("text MARK"));
    }

    @Test(timeout = TIMEOUT)
    public void becomesReadyWithoutAnyProgress() throws Exception
    {
        create("noprogress").start();
        awaitState(LiveEngineState.READY);
    }

    @Test(timeout = TIMEOUT)
    public void toleratesLogLinesBeforeTheFirstMessage() throws Exception
    {
        create("noise").start();
        awaitState(LiveEngineState.READY);
    }

    @Test(timeout = TIMEOUT)
    public void failsWhenTheStartTakesTooLong() throws Exception
    {
        create("endless", timings(Duration.ofSeconds(4), LONG, LONG), 256).start();
        CompletableFuture<LiveResult> request = engine.analyze(MODULE, "MARK");

        LiveResult result = get(request);
        assertEquals(LiveResult.Status.ENGINE_FAILED, result.status());
        assertEquals(LiveFailure.Reason.START_TIMEOUT, result.failure().reason());
        assertEquals(LiveEngineState.FAILED, engine.state());
        FakeServer.await("the end of the process", () -> !server.anyAlive());
    }

    @Test(timeout = TIMEOUT)
    public void failsWhenInitializeIsNotAnswered() throws Exception
    {
        create("silent", timings(Duration.ofSeconds(3), LONG, LONG), 256).start();
        awaitState(LiveEngineState.FAILED);
        assertEquals(LiveFailure.Reason.START_TIMEOUT, engine.failure().orElseThrow().reason());
    }

    @Test(timeout = TIMEOUT)
    public void failsWhenInitializeIsRefused() throws Exception
    {
        create("refuse").start();
        awaitState(LiveEngineState.FAILED);
        assertEquals(LiveFailure.Reason.INITIALIZE_REJECTED, engine.failure().orElseThrow().reason());
    }

    @Test(timeout = TIMEOUT)
    public void restartsLimitedNumberOfTimesAfterCrashInStart() throws Exception
    {
        create("crash").start();
        awaitState(LiveEngineState.FAILED);

        LiveFailure failure = engine.failure().orElseThrow();
        assertEquals(LiveFailure.Reason.CRASHED, failure.reason());
        assertEquals(Integer.valueOf(FakeLanguageServer.CRASH_EXIT), failure.exitCode());
        assertTrue(failure.detail().contains("cannot start"));
        assertEquals("the first start and two restarts", 3L, server.count("pid "));
        assertEquals(LiveResult.Status.ENGINE_FAILED, get(engine.analyze(MODULE, "MARK")).status());

        engine.start();
        FakeServer.await("another attempt", () -> server.count("pid ") > 3L);
    }

    @Test(timeout = TIMEOUT)
    public void restartsAfterCrashDuringAnalysis() throws Exception
    {
        create("normal").start();
        awaitState(LiveEngineState.READY);
        CompletableFuture<LiveResult> crashing = engine.analyze(MODULE, "CRASH");
        CompletableFuture<LiveResult> next = engine.analyze("Other/Module.bsl", "MARK");

        LiveResult failed = get(crashing);
        assertEquals(LiveResult.Status.ENGINE_FAILED, failed.status());
        assertEquals(LiveFailure.Reason.CRASHED, failed.failure().reason());
        assertEquals(LiveResult.Status.COMPLETE, get(next).status());
        assertEquals(2L, server.count("pid "));
        assertTrue(engine.failure().isEmpty());
    }

    @Test(timeout = TIMEOUT)
    public void restartsAfterBrokenMessage() throws Exception
    {
        create("normal").start();
        LiveResult failed = get(engine.analyze(MODULE, "BROKEN"));
        assertEquals(LiveFailure.Reason.PROTOCOL_ERROR, failed.failure().reason());
        assertEquals(LiveResult.Status.COMPLETE, get(engine.analyze(MODULE, "MARK")).status());
    }

    @Test(timeout = TIMEOUT)
    public void restartsAfterHangingRequest() throws Exception
    {
        create("normal", timings(LONG, Duration.ofSeconds(2), LONG), 256).start();
        LiveResult failed = get(engine.analyze(MODULE, "HANG"));
        assertEquals(LiveFailure.Reason.REQUEST_TIMEOUT, failed.failure().reason());
        assertEquals(LiveResult.Status.COMPLETE, get(engine.analyze(MODULE, "MARK")).status());
        assertEquals(2L, server.count("pid "));
    }

    @Test(timeout = TIMEOUT)
    public void failsOnGarbageOutput() throws Exception
    {
        create("garbage").start();
        awaitState(LiveEngineState.FAILED);
        assertEquals(LiveFailure.Reason.PROTOCOL_ERROR, engine.failure().orElseThrow().reason());
    }

    @Test(timeout = TIMEOUT)
    public void recognisesExhaustedHeap() throws Exception
    {
        create("memory", timings(LONG, LONG, LONG), 64).start();
        awaitState(LiveEngineState.FAILED);
        assertEquals(LiveFailure.Reason.OUT_OF_MEMORY, engine.failure().orElseThrow().reason());
        assertEquals("the same heap would not be enough again", 1L, server.count("pid "));
    }

    @Test(timeout = TIMEOUT)
    public void reportsMissingExecutable() throws Exception
    {
        LiveConfiguration configuration = LiveConfiguration.of("{}", Map.of(), Set.of(), Set.of(), Set.of());
        engine = new LiveEngine(LiveEngineSettings.of(folder.resolve("absent"), mirror, configuration,
            configuration.write(folder)));
        engine.start();
        awaitState(LiveEngineState.FAILED);
        assertEquals(LiveFailure.Reason.LAUNCH_FAILED, engine.failure().orElseThrow().reason());
    }

    @Test(timeout = TIMEOUT)
    public void rejectsErrorAnswerAndForeignPath() throws Exception
    {
        create("normal").start();
        assertEquals(LiveResult.Status.REJECTED, get(engine.analyze(MODULE, "ERROR")).status());
        assertEquals(LiveResult.Status.REJECTED, get(engine.analyze("../outside.bsl", "MARK")).status());
        assertEquals(LiveEngineState.READY, engine.state());
    }

    @Test(timeout = TIMEOUT)
    public void reportsParseError() throws Exception
    {
        create("normal").start();
        LiveResult result = get(engine.analyze(MODULE, "PARSE\nMARK"));
        assertEquals(LiveResult.Status.PARSE_ERROR, result.status());
        assertEquals("the rule is not in the profile", 1, result.diagnostics().size());
        assertFalse(get(engine.analyzePair(MODULE, "MARK", "PARSE")).complete());
    }

    @Test(timeout = TIMEOUT)
    public void newerRequestReplacesWaitingOne() throws Exception
    {
        create("slow").start();
        CompletableFuture<LiveResult> first = engine.analyze(MODULE, "первый");
        CompletableFuture<LiveResult> other = engine.analyze("Other/Module.bsl", "другой");
        CompletableFuture<LiveResult> second = engine.analyze(MODULE, "второй");

        assertEquals(LiveResult.Status.SUPERSEDED, get(first).status());
        assertEquals(LiveResult.Status.COMPLETE, get(second).status());
        assertEquals(LiveResult.Status.COMPLETE, get(other).status());
        assertEquals(0L, server.count("text первый"));
        assertEquals(1L, server.count("text второй"));
    }

    @Test(timeout = TIMEOUT)
    public void cancelsRunningAndWaitingRequests() throws Exception
    {
        create("normal").start();
        awaitState(LiveEngineState.READY);
        CompletableFuture<LiveResult> running = engine.analyze(MODULE, "HANG");
        FakeServer.await("the request", () -> server.count("textDocument/diagnostic") == 1L);
        CompletableFuture<LiveResult> waiting = engine.analyze("Other/Module.bsl", "лишний");
        waiting.cancel(true);
        running.cancel(true);

        assertEquals(LiveResult.Status.COMPLETE, get(engine.analyze(MODULE, "MARK")).status());
        assertEquals(1L, server.count("$/cancelRequest"));
        assertEquals(0L, server.count("text лишний"));
        assertEquals("the same process", 1L, server.count("pid "));
    }

    @Test(timeout = TIMEOUT)
    public void stopsDuringStart() throws Exception
    {
        create("silent").start();
        CompletableFuture<LiveResult> request = engine.analyze(MODULE, "MARK");
        FakeServer.await("the process", () -> server.count("initialize") == 1L);
        engine.stop(STOP);

        assertEquals(LiveEngineState.STOPPED, engine.state());
        assertEquals(LiveResult.Status.ENGINE_STOPPED, get(request).status());
        FakeServer.await("the end of the process", () -> !server.anyAlive());
        FakeServer.await("the end of the threads", () -> engineThreads() == 0L);
    }

    @Test(timeout = TIMEOUT)
    public void stopsRightAfterStart() throws Exception
    {
        create("normal").start();
        engine.stop(STOP);
        assertEquals(LiveEngineState.STOPPED, engine.state());
        FakeServer.await("the end of the threads", () -> engineThreads() == 0L);
        assertFalse(server.anyAlive());
    }

    @Test(timeout = TIMEOUT)
    public void killsWithoutTimeToWait() throws Exception
    {
        create("child").start();
        awaitState(LiveEngineState.READY);
        CompletableFuture<LiveResult> request = engine.analyze(MODULE, "HANG");
        FakeServer.await("the request", () -> server.count("textDocument/diagnostic") == 1L);
        engine.stop(Duration.ZERO);

        assertEquals(LiveResult.Status.ENGINE_STOPPED, get(request).status());
        FakeServer.await("the end of the process and its child", () -> !server.anyAlive());
        assertEquals(0L, server.count("shutdown"));
    }

    @Test(timeout = TIMEOUT)
    public void explicitStopIsFinalUntilStart() throws Exception
    {
        create("normal");
        assertEquals(LiveResult.Status.ENGINE_STOPPED, get(engine.analyze(MODULE, "MARK")).status());
        engine.start();
        awaitState(LiveEngineState.READY);
        engine.stop(STOP);
        assertEquals(LiveResult.Status.ENGINE_STOPPED, get(engine.analyze(MODULE, "MARK")).status());
        engine.start();
        assertEquals(LiveResult.Status.COMPLETE, get(engine.analyze(MODULE, "MARK")).status());
        engine.close();
        engine.start();
        assertEquals(LiveEngineState.STOPPED, engine.state());
    }

    @Test(timeout = TIMEOUT)
    public void listenerMayStopTheEngine() throws Exception
    {
        create("normal").addListener((state, failure) ->
        {
            if (state == LiveEngineState.READY)
            {
                engine.stop(STOP);
            }
        });
        engine.start();
        FakeServer.await("the stop from the listener", () -> states.contains(LiveEngineState.STOPPED));
    }

    @Test(timeout = TIMEOUT)
    public void idleEngineStopsAndWakesUp() throws Exception
    {
        create("normal", timings(LONG, LONG, Duration.ofMillis(300)), 256).start();
        FakeServer.await("the idle stop", () -> states.contains(LiveEngineState.STOPPED));
        assertFalse(server.anyAlive());

        assertEquals(LiveResult.Status.COMPLETE, get(engine.analyze(MODULE, "MARK")).status());
        assertEquals(2L, server.count("pid "));
    }

    @Test(timeout = TIMEOUT)
    public void remembersResultOfTheOldText() throws Exception
    {
        create("normal").start();
        LivePairResult first = get(engine.analyzePair(MODULE, "старый MARK", "новый"));
        assertTrue(first.complete());
        assertEquals(1, first.before().diagnostics().size());
        assertEquals(List.of(), first.after().diagnostics());
        assertEquals(1L, server.count("textDocument/didOpen"));
        assertEquals(1L, server.count("textDocument/didChange"));

        LivePairResult second = get(engine.analyzePair(MODULE, "старый MARK", "новый LONG"));
        assertEquals(first.before(), second.before());
        assertEquals(1, second.after().diagnostics().size());
        assertEquals("the old text is sent once", 1L, server.count("text старый MARK"));

        get(engine.analyzePair("Other/Module.bsl", "старый MARK", "новый"));
        assertEquals("another module is another result", 2L, server.count("text старый MARK"));

        LivePairResult same = get(engine.analyzePair(MODULE, "старый MARK", "старый MARK"));
        assertEquals(same.before(), same.after());
        assertEquals(2L, server.count("text старый MARK"));
        assertNotNull(same.after());
    }
}
