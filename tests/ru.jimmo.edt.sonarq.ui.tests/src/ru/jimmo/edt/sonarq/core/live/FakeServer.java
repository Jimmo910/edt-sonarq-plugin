/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Installs {@link FakeLanguageServer} into a folder and reads the log it writes. */
final class FakeServer
{
    private static final long WAIT_MILLIS = 30_000L;

    private final Path classes;
    private final Path log;

    FakeServer(Path folder) throws IOException
    {
        classes = folder.resolve("classes");
        log = folder.resolve("fake.log");
        // Copied from the class loader: inside OSGi the class path of the bundle is no use to another process.
        String resource = FakeLanguageServer.class.getName().replace('.', '/') + ".class";
        Path target = classes.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream content = FakeLanguageServer.class.getResourceAsStream("/" + resource))
        {
            Files.copy(content, target);
        }
    }

    List<String> command(String mode)
    {
        return List.of(java(), "-cp", classes.toString(), FakeLanguageServer.class.getName(), mode, log.toString());
    }

    static String java()
    {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    List<String> log()
    {
        try
        {
            return Files.exists(log) ? Files.readAllLines(log, StandardCharsets.UTF_8) : List.of();
        }
        catch (IOException e)
        {
            // Read in the middle of a write; the caller asks again.
            return List.of();
        }
    }

    long count(String prefix)
    {
        return log().stream().filter(line -> line.startsWith(prefix)).count();
    }

    /** The processes of all started servers and of their children. */
    List<Long> pids()
    {
        return log().stream().filter(line -> line.startsWith("pid ")).map(line -> Long.valueOf(line.substring(4)))
            .toList();
    }

    boolean anyAlive()
    {
        return pids().stream().anyMatch(
            pid -> ProcessHandle.of(pid.longValue()).map(ProcessHandle::isAlive).orElse(Boolean.FALSE).booleanValue());
    }

    static void await(String what, BooleanSupplier condition) throws InterruptedException
    {
        long deadline = System.nanoTime() + WAIT_MILLIS * 1_000_000L;
        while (!condition.getAsBoolean())
        {
            if (System.nanoTime() - deadline > 0L)
            {
                throw new AssertionError("Did not happen in time: " + what);
            }
            Thread.sleep(10L);
        }
    }
}
