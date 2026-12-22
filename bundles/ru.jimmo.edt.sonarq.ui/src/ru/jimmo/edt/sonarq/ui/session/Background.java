/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

/**
 * Runs the slow work of one session outside its lane and brings every result back to the lane, also that of cancelled
 * work, so that the caller always knows when it is over.
 */
final class Background
{
    private final Executor pool;

    private final Executor lane;

    private final Set<Cancellation> running = ConcurrentHashMap.newKeySet();

    private volatile boolean closed;

    /**
     * @param pool runs the work, not {@code null}
     * @param lane gets the results, not {@code null}
     */
    Background(Executor pool, Executor lane)
    {
        this.pool = pool;
        this.lane = lane;
    }

    /**
     * Starts work.
     *
     * @param <T> the type of the result
     * @param work the work, not {@code null}
     * @param done gets, on the lane, the result and {@code null}, or {@code null} and the failure; cancelled work fails
     *     with {@link OperationCanceledException}. Not {@code null}
     * @return cancels the work, never {@code null}
     */
    <T> Cancellation run(Work<T> work, BiConsumer<T, Exception> done)
    {
        return run(new Cancellation(), work, done);
    }

    /**
     * Starts work with a cancellation of the caller, for example one that also follows the progress.
     *
     * @param <T> the type of the result
     * @param cancellation cancels the work, not {@code null}
     * @param work the work, not {@code null}
     * @param done as in {@link #run(Work, BiConsumer)}
     * @return {@code cancellation}
     */
    <T> Cancellation run(Cancellation cancellation, Work<T> work, BiConsumer<T, Exception> done)
    {
        running.add(cancellation);
        if (closed)
        {
            cancellation.cancel();
        }
        pool.execute(() ->
        {
            T result = null;
            Exception failure = null;
            try
            {
                cancellation.check();
                result = work.run(cancellation);
                cancellation.check();
            }
            catch (Exception e)
            {
                failure = e;
            }
            catch (LinkageError | StackOverflowError e)
            {
                failure = new IllegalStateException(e);
            }
            running.remove(cancellation);
            T delivered = failure == null ? result : null;
            Exception problem = failure;
            lane.execute(() -> done.accept(delivered, problem));
        });
        return cancellation;
    }

    /**
     * Runs work that must not be cancelled.
     *
     * @param work the work, not {@code null}
     * @param done called on the lane when the work is over, not {@code null}
     */
    void runToEnd(Runnable work, Runnable done)
    {
        pool.execute(() ->
        {
            try
            {
                work.run();
            }
            finally
            {
                lane.execute(done);
            }
        });
    }

    /** Cancels everything that runs and everything started from now on. May be called from any thread. */
    void close()
    {
        closed = true;
        running.forEach(Cancellation::cancel);
    }

    /**
     * Slow work.
     *
     * @param <T> the type of the result
     */
    @FunctionalInterface
    interface Work<T>
    {
        /**
         * @param cancellation tells when the work has to end, not {@code null}
         * @return the result, may be {@code null}
         * @throws Exception when it fails
         */
        T run(Cancellation cancellation) throws Exception;
    }

    /** Cancels one piece of work. It is a progress monitor, because that is what the slow operations ask. */
    static class Cancellation extends NullProgressMonitor
    {
        /** Asks the work to end. May be called from any thread. */
        final void cancel()
        {
            setCanceled(true);
        }

        private void check()
        {
            if (isCanceled())
            {
                throw new OperationCanceledException();
            }
        }
    }
}
