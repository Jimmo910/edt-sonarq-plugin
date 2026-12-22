/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Tests for {@link EngineSlot}; how sessions share it is tested in {@link ProjectSessionLiveTest}. */
public class EngineSlotTest
{
    private final ManualScheduler scheduler = new ManualScheduler();

    private final EngineSlot slot = new EngineSlot(scheduler);

    private int granted;

    private final EngineSlot.Client client = new EngineSlot.Client()
    {
        @Override
        public void granted()
        {
            granted++;
        }

        @Override
        public void revoked()
        {
            throw new AssertionError("Nobody else wants it");
        }
    };

    @Test
    public void theActiveClientGetsTheEngine()
    {
        slot.request(client);
        assertEquals(0, granted);
        slot.setActive(client);
        assertEquals(1, granted);
    }

    @Test
    public void nobodyGetsItAfterTheEnd()
    {
        slot.setActive(client);
        slot.close();
        slot.request(client);
        assertEquals(0, granted);
        assertEquals(0, scheduler.timers());
    }
}
