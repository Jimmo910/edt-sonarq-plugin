/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.function.BiConsumer;

import ru.jimmo.edt.sonarq.core.localanalysis.AnalysisProgress;
import ru.jimmo.edt.sonarq.core.localanalysis.EngineProgress;

/**
 * Cancels a check of the whole project and passes its progress on, but not every update: of those that come too fast
 * only the newest one.
 */
final class CheckMonitor extends Background.Cancellation implements AnalysisProgress
{
    /** The pause between two updates in milliseconds. */
    static final long REPORT_PAUSE = 500;

    private final SessionContext context;

    private final BiConsumer<CheckMonitor, EngineProgress> shown;

    /** The update that waits for its time, or {@code null}. */
    private EngineProgress waiting;

    private long nextReport;

    /**
     * @param context the session, not {@code null}
     * @param shown gets this and the progress on the lane, also after the check was cancelled or has ended, not
     *     {@code null}
     */
    CheckMonitor(SessionContext context, BiConsumer<CheckMonitor, EngineProgress> shown)
    {
        this.context = context;
        this.shown = shown;
        this.nextReport = context.scheduler().now();
    }

    @Override
    public synchronized void analyzed(EngineProgress progress)
    {
        boolean planned = waiting != null;
        waiting = progress;
        if (!planned)
        {
            context.scheduler().schedule(this::report, Math.max(0, nextReport - context.scheduler().now()));
        }
    }

    private synchronized void report()
    {
        EngineProgress newest = waiting;
        waiting = null;
        nextReport = context.scheduler().now() + REPORT_PAUSE;
        context.lane().execute(() -> shown.accept(this, newest));
    }
}
