/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Tests for {@link EngineProgress}, with lines as the engine writes them. */
public class EngineProgressTest
{
    @Test
    public void theNumbersAndTheTimesAreRead()
    {
        assertEquals(new EngineProgress(665, 2184, 25, 57), EngineProgress.parse(
            "Analyzing files...  30% [======                ]  665/2184 (0:00:25 / 0:00:57) "));
        assertEquals(new EngineProgress(2184, 2184, 107, 0), EngineProgress.parse(
            "Analyzing files... 100% [======================] 2184/2184 (0:01:47 / 0:00:00) "));
        assertEquals(new EngineProgress(1200, 15367, 3725, 36_000), EngineProgress.parse(
            "Analyzing files...   7% [=                    ] 1200/15367 (1:02:05 / 10:00:00) "));
    }

    @Test
    public void otherBarsAndMissingTimesAreAccepted()
    {
        assertEquals(new EngineProgress(0, 2184, 0, EngineProgress.UNKNOWN),
            EngineProgress.parse("Analyzing files...   0% [                      ]    0/2184 (0:00:00 / ?) "));
        assertEquals(new EngineProgress(5, 10, EngineProgress.UNKNOWN, EngineProgress.UNKNOWN),
            EngineProgress.parse("Analyzing files 50% │███▌   │ 5/10"));
        assertEquals("never more than all", new EngineProgress(10, 10, 1, 0),
            EngineProgress.parse("Analyzing files... 100% [==] 11/10 (0:00:01 / 0:00:00)"));
    }

    @Test
    public void everythingElseIsNotProgress()
    {
        for (String line : new String[] { "", "Analyzing files...", "Analyzing files...   0% [   ] 0/0 (0:00:00 / ?)",
            "Analyzing files...  30% [======                ]  665/2184 (0:00:25 / 0:0",
            "Analyzing files...  30% [===   ]  665/2184 (0:00:25 / 0:00:57) java.lang.OutOfMemoryError: heap",
            "Reading 30% [===   ]  665/2184 (0:00:25 / 0:00:57)",
            "Analyzing files...  30% [===   ]  99999999999/99999999999 (0:00:25 / 0:00:57)",
            "WARNING: A restricted method in java.lang.System has been called" })
        {
            assertNull(line, EngineProgress.parse(line));
        }
    }
}
