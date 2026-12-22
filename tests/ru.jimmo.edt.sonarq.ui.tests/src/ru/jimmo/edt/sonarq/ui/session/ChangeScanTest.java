/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.state.ProjectIssues;

/** Tests for {@link ChangeScan} with scans that end when the test says so. */
public class ChangeScanTest
{
    private final Deque<Runnable> pool = new ArrayDeque<>();

    private final List<ChangeScan.Result> results = new ArrayList<>();

    private String base = "main";

    private SessionKit kit;

    private ChangeScan scan;

    @Before
    public void setUp() throws Exception
    {
        kit = new SessionKit();
        scan = new ChangeScan(new SessionContext(kit.host, kit.scheduler, kit.scheduler,
            new Background(pool::add, kit.scheduler), new ProjectIssues(Runnable::run), () ->
            {
            }), () -> base, results::add);
    }

    @After
    public void tearDown()
    {
        kit.close();
    }

    /** Begins a scan and leaves it running. */
    private void begin()
    {
        scan.request();
        kit.scheduler.run();
        assertEquals(1, pool.size());
    }

    private void end()
    {
        pool.remove().run();
        kit.scheduler.run();
    }

    @Test
    public void aSaveDuringAScanIsToldWithItsResult()
    {
        begin();
        scan.filesChanged(List.of(SessionKit.A));
        scan.filesChanged(List.of(SessionKit.B));
        end();
        assertEquals(1, results.size());
        assertEquals(Set.of(SessionKit.A, SessionKit.B), results.get(0).saved());

        kit.scheduler.advance(ChangeScan.PERIOD - 1);
        assertEquals("the next scan waits", 0, pool.size());
        kit.scheduler.advance(1);
        end();
        assertEquals(Set.of(), results.get(1).saved());
        kit.scheduler.advance(10 * ChangeScan.PERIOD);
        assertEquals("one is enough", 0, pool.size());
    }

    @Test
    public void constantSavingDoesNotHideTheResults()
    {
        begin();
        for (int i = 1; i <= 5; i++)
        {
            scan.filesChanged(List.of(SessionKit.A));
            end();
            assertEquals(i, results.size());
            scan.filesChanged(List.of(SessionKit.A));
            kit.scheduler.advance(ChangeScan.PERIOD);
            assertEquals(1, pool.size());
        }
    }

    @Test
    public void savesAreCollected()
    {
        scan.filesChanged(List.of(SessionKit.A));
        kit.scheduler.advance(ChangeScan.SAVE_PAUSE - 1);
        scan.filesChanged(List.of(SessionKit.B));
        assertEquals(0, pool.size());
        kit.scheduler.advance(1);
        assertEquals(1, pool.size());
    }

    @Test
    public void anotherHeadVoidsTheRunningScan()
    {
        begin();
        scan.comparisonChanged();
        end();
        assertEquals(List.of(), results);
        end();
        assertEquals("the next one begins at once", 1, results.size());
        assertEquals(0, pool.size());
    }

    @Test
    public void anotherBaseBranchVoidsTheRunningScan()
    {
        begin();
        base = "feature";
        end();
        assertEquals(List.of(), results);
        end();
        assertEquals(1, results.size());
    }

    @Test
    public void nothingIsToldAfterTheEnd()
    {
        begin();
        scan.filesChanged(List.of(SessionKit.A));
        scan.stop();
        end();
        scan.request();
        scan.filesChanged(List.of(SessionKit.A));
        assertEquals(List.of(), results);
        assertEquals(0, kit.scheduler.timers());
    }
}
