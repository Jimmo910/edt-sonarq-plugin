/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.core.runtime.IProgressMonitor;

/**
 * Runs the tests of the connection. They may end in another order than they were started in, and only the last one says
 * something about what the form shows. Must be used on one thread, the one that shows the outcomes.
 */
final class ConnectionTests
{
    private final Consumer<Consumer<IProgressMonitor>> background;

    private final Consumer<Runnable> form;

    /** The number of the last test. */
    private int last;

    /**
     * @param background runs a test in another thread, not {@code null}
     * @param form brings an outcome to the thread of the form, not {@code null}
     */
    ConnectionTests(Consumer<Consumer<IProgressMonitor>> background, Consumer<Runnable> form)
    {
        this.background = background;
        this.form = form;
    }

    /**
     * Starts a test; from now on the outcomes of the earlier ones are dropped.
     *
     * @param test the test, not {@code null}
     * @param show shows its outcome, unless another test was started meanwhile, not {@code null}
     */
    void start(Function<IProgressMonitor, ConnectionCheck.Outcome> test, Consumer<ConnectionCheck.Outcome> show)
    {
        last++;
        int number = last;
        background.accept(monitor ->
        {
            ConnectionCheck.Outcome outcome = test.apply(monitor);
            form.accept(() ->
            {
                if (number == last)
                {
                    show.accept(outcome);
                }
            });
        });
    }
}
