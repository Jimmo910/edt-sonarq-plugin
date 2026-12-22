/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import ru.jimmo.edt.sonarq.core.live.LiveEngine;
import ru.jimmo.edt.sonarq.core.live.LiveEngineListener;
import ru.jimmo.edt.sonarq.core.live.LiveResult;

/** A {@link LiveEngine} as the sessions use it. */
public interface LiveAnalyzer
{
    /**
     * @param listener follows the state, see {@link LiveEngine#addListener}, not {@code null}
     */
    void addListener(LiveEngineListener listener);

    /** Starts the engine in the background, also after it stopped by itself because it was idle. */
    void start();

    /**
     * Analyses a text, see {@link LiveEngine#analyze}. Cancelling the future withdraws the request.
     *
     * @param modulePath the path of the module inside the mirror, not {@code null}
     * @param text the text, not {@code null}
     * @return the result; never fails
     */
    CompletableFuture<LiveResult> analyze(String modulePath, String text);

    /**
     * Stops the engine for good and waits for its processes to end. May be called again, also by another thread.
     *
     * @param budget the longest time to wait; the processes are killed even when it is zero, not {@code null}
     */
    void close(Duration budget);

    /**
     * @param engine the engine, not {@code null}
     * @return the engine behind this interface, never {@code null}
     */
    static LiveAnalyzer of(LiveEngine engine)
    {
        return new LiveAnalyzer()
        {
            @Override
            public void addListener(LiveEngineListener listener)
            {
                engine.addListener(listener);
            }

            @Override
            public void start()
            {
                engine.start();
            }

            @Override
            public CompletableFuture<LiveResult> analyze(String modulePath, String text)
            {
                return engine.analyze(modulePath, text);
            }

            @Override
            public void close(Duration budget)
            {
                engine.close(budget);
            }
        };
    }
}
