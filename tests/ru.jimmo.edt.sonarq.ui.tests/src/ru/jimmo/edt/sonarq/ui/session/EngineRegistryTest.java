/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.time.Duration;

import org.junit.Test;

/** Tests for {@link EngineRegistry}. */
public class EngineRegistryTest
{
    private final FakeEngines engines = new FakeEngines();

    private final EngineRegistry registry = new EngineRegistry(engines);

    private LiveAnalyzer create() throws Exception
    {
        return registry.create(Path.of("engine"), Path.of("mirror"), null);
    }

    @Test
    public void enginesThatAreLeftEndHere() throws Exception
    {
        create().start();
        create().start();
        assertEquals(2, engines.running());
        registry.closeAll(Duration.ZERO);
        assertEquals(0, engines.running());
    }

    @Test
    public void noEngineStartsAfterTheEnd() throws Exception
    {
        LiveAnalyzer engine = create();
        registry.closeAll(Duration.ZERO);
        engine.start();
        create().start();
        assertEquals(0, engines.running());
        assertEquals(0, engines.last().starts);
    }

    @Test
    public void aClosedEngineIsForgotten() throws Exception
    {
        LiveAnalyzer engine = create();
        engine.start();
        engine.close(Duration.ZERO);
        assertTrue(engines.last().closed);
        engines.last().closed = false;
        registry.closeAll(Duration.ZERO);
        assertEquals("not closed twice", 1, engines.running());
    }
}
