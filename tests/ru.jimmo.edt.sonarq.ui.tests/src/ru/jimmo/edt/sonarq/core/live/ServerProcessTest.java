/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;

/** Tests {@link ServerProcess} on a system that refuses to list processes. */
public class ServerProcessTest
{
    private static final long TIMEOUT = 90_000L;

    private Path folder;
    private FakeServer server;

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("sonarq-process").toRealPath();
        server = new FakeServer(folder);
    }

    @After
    public void tearDown()
    {
        TempDirectories.delete(folder);
    }

    @Test(timeout = TIMEOUT)
    public void stopsWithoutListOfProcesses() throws Exception
    {
        endsWithoutListOfProcesses(process -> process.stop(Duration.ofSeconds(20), false));
    }

    @Test(timeout = TIMEOUT)
    public void killsWithoutListOfProcesses() throws Exception
    {
        endsWithoutListOfProcesses(ServerProcess::kill);
    }

    private void endsWithoutListOfProcesses(Consumer<ServerProcess> end) throws Exception
    {
        LiveConfiguration configuration = LiveConfiguration.of("{}", Map.of(), Set.of(), Set.of(), Set.of());
        LiveEngineSettings settings = new LiveEngineSettings(server.command("silent"), folder, configuration,
            configuration.write(folder.resolve("configuration")), 64, LiveTimings.DEFAULT);
        ServerProcess process = ServerProcess.launch(settings, new SilentListener(), parent ->
        {
            throw new RuntimeException("Operation not permitted");
        });
        CompletableFuture<JsonElement> pending;
        try
        {
            process.start();
            pending = process.connection().request("initialize", null, Duration.ofSeconds(60));
            FakeServer.await("the request", () -> server.count("initialize") == 1L);
            assertFalse(pending.isDone());
        }
        finally
        {
            end.accept(process);
        }
        assertTrue("the request is completed", pending.isCompletedExceptionally());
        assertEquals(LspClosedException.Reason.CLOSED, process.connection().closed().reason());
        List<Long> pids = server.pids();
        assertEquals(1, pids.size());
        FakeServer.await("the end of the process", () -> !FakeServer.anyAlive(pids));
    }

    /** Ignores everything. */
    private static final class SilentListener implements LspListener
    {
        @Override
        public void notificationReceived(String method, JsonObject params)
        {
            // Not needed here.
        }

        @Override
        public void progressCreated(JsonElement token)
        {
            // Not needed here.
        }

        @Override
        public void connectionClosed()
        {
            // Not needed here.
        }
    }
}
