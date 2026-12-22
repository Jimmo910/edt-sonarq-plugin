/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.Test;

/** Tests for {@link ConnectionTests}. */
public class ConnectionTestsTest
{
    private final List<Consumer<IProgressMonitor>> running = new ArrayList<>();

    private final List<String> shown = new ArrayList<>();

    private final ConnectionTests tests = new ConnectionTests(running::add, Runnable::run);

    private void start(String text)
    {
        tests.start(_ -> new ConnectionCheck.Outcome(true, text, text), outcome -> shown.add(outcome.text()));
    }

    private void end(int number)
    {
        running.get(number).accept(new NullProgressMonitor());
    }

    @Test
    public void aLateAnswerChangesNothing()
    {
        start("first");
        start("second");
        end(1);
        assertEquals(List.of("second"), shown);
        end(0);
        assertEquals(List.of("second"), shown);
    }

    @Test
    public void anEarlierAnswerDoesNotEndTheWaitForTheLastOne()
    {
        start("first");
        start("second");
        end(0);
        assertEquals(List.of(), shown);
        end(1);
        assertEquals(List.of("second"), shown);
    }
}
