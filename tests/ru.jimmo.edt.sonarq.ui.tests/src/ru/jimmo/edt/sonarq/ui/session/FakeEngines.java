/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.live.LiveConfiguration;
import ru.jimmo.edt.sonarq.core.live.LiveDiagnostic;
import ru.jimmo.edt.sonarq.core.live.LiveEngineListener;
import ru.jimmo.edt.sonarq.core.live.LiveEngineState;
import ru.jimmo.edt.sonarq.core.live.LiveFailure;
import ru.jimmo.edt.sonarq.core.live.LiveRange;
import ru.jimmo.edt.sonarq.core.live.LiveResult;
import ru.jimmo.edt.sonarq.core.live.LiveResult.Status;
import ru.jimmo.edt.sonarq.core.live.MirrorChanges;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Makes engines without processes. They report every line with the word MARK; PARSE stands for a syntax error. */
final class FakeEngines implements EngineHost
{
    static final String MESSAGE = "Magic";

    static final MirrorChanges NOTHING = new MirrorChanges(0, 0, 0);

    final List<FakeAnalyzer> engines = new CopyOnWriteArrayList<>();

    volatile boolean installed = true;

    volatile int installations;

    volatile IOException installationFailure;

    volatile IOException mirrorFailure;

    /** What the next refresh of the mirror tells. */
    volatile MirrorChanges changes = NOTHING;

    volatile int mirrorRefreshes;

    /** Run once in the middle of a refresh of the mirror. */
    final AtomicReference<Runnable> duringMirror = new AtomicReference<>();

    /** How many refreshes of the mirror run now, and how many ran at most. */
    private int mirrorsNow;

    volatile int mirrorsAtOnce;

    /** Whether new engines become ready by themselves. */
    volatile boolean ready = true;

    /** Whether new engines answer by themselves. */
    volatile boolean answering = true;

    @Override
    public boolean isInstalled(SessionSettings settings)
    {
        return installed;
    }

    @Override
    public Path install(SessionSettings settings, IProgressMonitor monitor) throws IOException
    {
        installations++;
        if (installationFailure != null)
        {
            throw installationFailure;
        }
        installed = true;
        return Path.of("engine");
    }

    @Override
    public Mirror refreshMirror(String project, Path source, BooleanSupplier cancelled) throws IOException
    {
        mirrorRefreshes++;
        mirrorsNow++;
        mirrorsAtOnce = Math.max(mirrorsAtOnce, mirrorsNow);
        try
        {
            Runnable hook = duringMirror.getAndSet(null);
            if (hook != null)
            {
                hook.run();
            }
            if (mirrorFailure != null)
            {
                throw mirrorFailure;
            }
            MirrorChanges told = changes;
            changes = NOTHING;
            return new Mirror(source, told);
        }
        finally
        {
            mirrorsNow--;
        }
    }

    @Override
    public LiveAnalyzer create(Path executable, Path mirrorRoot, LiveConfiguration configuration)
    {
        FakeAnalyzer engine = new FakeAnalyzer(configuration, ready, answering);
        engines.add(engine);
        return engine;
    }

    /** The engine made last. */
    FakeAnalyzer last()
    {
        return engines.get(engines.size() - 1);
    }

    /** The engines that were started and not closed. */
    long running()
    {
        return engines.stream().filter(engine -> engine.starts > 0 && !engine.closed).count();
    }

    record Request(String module, String text, CompletableFuture<LiveResult> answer)
    {
    }

    static final class FakeAnalyzer implements LiveAnalyzer
    {
        final LiveConfiguration configuration;

        final List<Request> requests = new CopyOnWriteArrayList<>();

        volatile boolean ready;

        volatile boolean answering;

        volatile int starts;

        volatile boolean closed;

        private final List<LiveEngineListener> listeners = new CopyOnWriteArrayList<>();

        FakeAnalyzer(LiveConfiguration configuration, boolean ready, boolean answering)
        {
            this.configuration = configuration;
            this.ready = ready;
            this.answering = answering;
        }

        @Override
        public void addListener(LiveEngineListener listener)
        {
            listeners.add(listener);
        }

        @Override
        public void start()
        {
            starts++;
            tell(LiveEngineState.STARTING, null);
            if (ready)
            {
                tell(LiveEngineState.READY, null);
            }
        }

        void tell(LiveEngineState state, LiveFailure failure)
        {
            listeners.forEach(listener -> listener.stateChanged(state, Optional.ofNullable(failure)));
        }

        @Override
        public CompletableFuture<LiveResult> analyze(String modulePath, String text)
        {
            Request request = new Request(modulePath, text, new CompletableFuture<>());
            requests.add(request);
            if (answering)
            {
                answer(request);
            }
            return request.answer();
        }

        void answer(Request request)
        {
            List<LiveDiagnostic> found = new ArrayList<>();
            String[] lines = request.text().split("\n", -1);
            for (int line = 0; line < lines.length; line++)
            {
                if (lines[line].contains("MARK"))
                {
                    found.add(new LiveDiagnostic(FakeSonar.RULE, SonarSeverity.MAJOR, MESSAGE,
                        new LiveRange(line, 0, line, lines[line].length())));
                }
            }
            finish(request, request.text().contains("PARSE") ? Status.PARSE_ERROR : Status.COMPLETE, found, null);
        }

        void finish(Request request, Status status, List<LiveDiagnostic> found, LiveFailure failure)
        {
            request.answer().complete(new LiveResult(request.module(), status, found,
                configuration.evaluatedRules(), "1.0", configuration.fingerprint(), failure));
        }

        /** The requests nobody answered or withdrew. */
        List<Request> open()
        {
            return requests.stream().filter(request -> !request.answer().isDone()).toList();
        }

        @Override
        public void close(Duration budget)
        {
            closed = true;
        }
    }
}
