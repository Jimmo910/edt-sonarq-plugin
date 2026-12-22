/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.util.function.BooleanSupplier;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

/**
 * Binds a progress monitor to the server calls a thread makes, so cancelling the monitor aborts the request
 * that is running at that moment.
 *
 * <p>The client is shared between jobs, and the calls reach it through interfaces that carry no monitor, so
 * the binding is scoped to the calling thread instead of being a client field or a parameter of every call.
 * A caller that binds nothing keeps working: its requests are limited by the timeout and thread interruption.
 */
public final class RequestCancellation
{
    private static final ScopedValue<BooleanSupplier> CURRENT = ScopedValue.newInstance();

    private RequestCancellation()
    {
    }

    /**
     * Work that calls the server.
     *
     * @param <T> the result type
     */
    @FunctionalInterface
    public interface ServerWork<T>
    {
        /**
         * Does the work.
         *
         * @return the result, may be {@code null}
         * @throws SonarServerException if a server call fails
         */
        T run() throws SonarServerException;
    }

    /**
     * Runs work whose server requests are aborted once the monitor is cancelled.
     *
     * @param <T> the result type
     * @param monitor the monitor to watch, not {@code null}
     * @param work the work, run in the calling thread, not {@code null}
     * @return the result of the work
     * @throws SonarServerException if a server call fails
     * @throws OperationCanceledException if the monitor is cancelled during a server call
     */
    public static <T> T callWith(IProgressMonitor monitor, ServerWork<T> work) throws SonarServerException
    {
        BooleanSupplier cancelled = monitor::isCanceled;
        return ScopedValue.where(CURRENT, cancelled).<T, SonarServerException>call(work::run);
    }

    /**
     * Throws if the monitor bound to the calling thread is cancelled.
     *
     * @throws OperationCanceledException if it is
     */
    static void check()
    {
        if (CURRENT.isBound() && CURRENT.get().getAsBoolean())
        {
            throw new OperationCanceledException();
        }
    }
}
