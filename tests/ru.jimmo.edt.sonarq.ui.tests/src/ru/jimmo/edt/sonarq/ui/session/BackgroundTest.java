/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.runtime.OperationCanceledException;
import org.junit.Test;

/** Tests for {@link Background}. */
public class BackgroundTest
{
    private final List<Object> log = new ArrayList<>();

    private final Background background = new Background(Runnable::run, Runnable::run);

    @Test
    public void workStartedAfterTheEndIsNotDone()
    {
        background.close();
        background.run(monitor -> log.add("work"), (result, failure) -> log.add(failure));
        assertEquals(1, log.size());
        assertTrue(log.get(0) instanceof OperationCanceledException);
    }

    @Test
    public void whatMustNotBeCancelledIsDoneAlsoAfterTheEnd()
    {
        background.close();
        background.runToEnd(() -> log.add("work"), () -> log.add("done"));
        assertEquals(List.of("work", "done"), log);
    }
}
