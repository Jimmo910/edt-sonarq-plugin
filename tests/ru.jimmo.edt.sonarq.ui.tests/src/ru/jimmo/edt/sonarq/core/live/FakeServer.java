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
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/** Installs {@link FakeLanguageServer} into a folder and reads the log it writes. */
public final class FakeServer
{
    private static final long WAIT_MILLIS = 30_000L;

    private final Path classes;
    private final Path log;

    /**
     * @param folder a folder for the class and the log
     */
    public FakeServer(Path folder) throws IOException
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

    /** The command that starts the server with a behaviour. */
    public List<String> command(String mode)
    {
        return List.of(java(), "-cp", classes.toString(), FakeLanguageServer.class.getName(), mode, log.toString());
    }

    /**
     * Makes a launcher script, as the server has when it is installed.
     *
     * @param file the script, not {@code null}
     * @param mode the behaviour of the server, not {@code null}
     */
    void createLauncher(Path file, String mode) throws IOException
    {
        String command = command(mode).stream().map(part -> '"' + part + '"').collect(Collectors.joining(" "));
        Files.createDirectories(file.getParent());
        Files.writeString(file, "#!/bin/sh\n" + command + " \"$@\"\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"));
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

    /** Counts the lines of the log that begin with a text. */
    public long count(String prefix)
    {
        return log().stream().filter(line -> line.startsWith(prefix)).count();
    }

    /** The processes of all started servers and of their children. */
    public List<Long> pids()
    {
        return log().stream().filter(line -> line.startsWith("pid ")).map(line -> Long.valueOf(line.substring(4)))
            .toList();
    }

    /** Tells whether any of the processes still runs. */
    public boolean anyAlive()
    {
        return anyAlive(pids());
    }

    static boolean anyAlive(List<Long> pids)
    {
        return pids.stream().anyMatch(
            pid -> ProcessHandle.of(pid.longValue()).map(ProcessHandle::isAlive).orElse(Boolean.FALSE).booleanValue());
    }

    /** Waits for a condition, and fails when it does not come true. */
    public static void await(String what, BooleanSupplier condition) throws InterruptedException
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
