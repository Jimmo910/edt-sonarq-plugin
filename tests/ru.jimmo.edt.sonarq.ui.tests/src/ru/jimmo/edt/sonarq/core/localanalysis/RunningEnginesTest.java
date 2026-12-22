/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

import org.junit.After;
import org.junit.Test;

/** Tests for {@link RunningEngines}. */
public class RunningEnginesTest
{
    private static final Path FOLDER = Path.of("engines");

    private final FakeProcess process = new FakeProcess();

    @After
    public void tearDown()
    {
        process.end();
    }

    @Test
    public void aProcessIsKnownUntilItEnds() throws Exception
    {
        Path launcher = FOLDER.resolve("1.0.1").resolve("launcher");
        RunningEngines.add(launcher, process);
        assertEquals(Optional.of(launcher), RunningEngines.findIn(FOLDER));
        assertEquals(Optional.empty(), RunningEngines.findIn(FOLDER.resolve("1.0.10")));
        assertFalse(RunningEngines.awaitEnd(FOLDER, Duration.ZERO));
        assertTrue("another folder", RunningEngines.awaitEnd(FOLDER.resolve("1.0.10"), Duration.ZERO));

        process.end();
        assertEquals(Optional.empty(), RunningEngines.findIn(FOLDER));
        assertTrue(RunningEngines.awaitEnd(FOLDER, Duration.ZERO));
    }
}
