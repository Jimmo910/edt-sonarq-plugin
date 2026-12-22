/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.live.LiveConfiguration;
import ru.jimmo.edt.sonarq.core.live.LiveEngineListener;
import ru.jimmo.edt.sonarq.core.live.LiveResult;

/**
 * Knows every started engine of all sessions. A session ends its engine in the background; when the threads for that
 * are gone or busy, {@link #closeAll} ends it in the calling thread, so that no process outlives the plug-in.
 */
final class EngineRegistry implements EngineHost
{
    private final EngineHost host;

    /** The engines that were started and have not ended. Guarded by {@code this}, as the flag. */
    private final Set<Registered> started = new LinkedHashSet<>();

    private boolean closed;

    /**
     * @param host makes the engines, not {@code null}
     */
    EngineRegistry(EngineHost host)
    {
        this.host = host;
    }

    /**
     * Ends all engines in the calling thread. None can be started any more. An engine that is being ended by another
     * thread is waited for.
     *
     * @param budget the longest time to wait for the processes; they are killed even when it is zero, not {@code null}
     */
    void closeAll(Duration budget)
    {
        long deadline = System.nanoTime() + budget.toNanos();
        List<Registered> ending;
        synchronized (this)
        {
            closed = true;
            ending = List.copyOf(started);
        }
        for (Registered engine : ending)
        {
            engine.close(Duration.ofNanos(Math.max(0, deadline - System.nanoTime())));
        }
    }

    private synchronized boolean add(Registered engine)
    {
        if (!closed)
        {
            started.add(engine);
        }
        return !closed;
    }

    private synchronized void remove(Registered engine)
    {
        started.remove(engine);
    }

    @Override
    public boolean isInstalled(SessionSettings settings)
    {
        return host.isInstalled(settings);
    }

    @Override
    public Path install(SessionSettings settings, IProgressMonitor monitor) throws IOException
    {
        return host.install(settings, monitor);
    }

    @Override
    public Mirror refreshMirror(String project, Path source, BooleanSupplier cancelled) throws IOException
    {
        return host.refreshMirror(project, source, cancelled);
    }

    @Override
    public LiveAnalyzer create(Path executable, Path mirrorRoot, LiveConfiguration configuration) throws IOException
    {
        return new Registered(host.create(executable, mirrorRoot, configuration));
    }

    /** An engine that is known from its first start to its end. */
    private final class Registered implements LiveAnalyzer
    {
        private final LiveAnalyzer engine;

        Registered(LiveAnalyzer engine)
        {
            this.engine = engine;
        }

        @Override
        public void addListener(LiveEngineListener listener)
        {
            engine.addListener(listener);
        }

        @Override
        public void start()
        {
            // An engine closed after this check does not start any more by itself.
            if (add(this))
            {
                engine.start();
            }
        }

        @Override
        public CompletableFuture<LiveResult> analyze(String modulePath, String text)
        {
            return engine.analyze(modulePath, text);
        }

        @Override
        public void close(Duration budget)
        {
            try
            {
                engine.close(budget);
            }
            finally
            {
                remove(this);
            }
        }
    }
}
