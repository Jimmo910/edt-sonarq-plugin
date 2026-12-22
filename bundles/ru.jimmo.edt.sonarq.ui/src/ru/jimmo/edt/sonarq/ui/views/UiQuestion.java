/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Asks a yes/no question on the UI thread from a background job without ever hanging that job. */
final class UiQuestion
{
    private static final long POLL_MILLIS = 200L;

    private UiQuestion()
    {
    }

    /**
     * Posts the question and waits for the answer. Must not be called on the UI thread.
     *
     * <p>The wait is a poll rather than a synchronous UI call: the display can go away, or the job be
     * cancelled by a closing view, while the question is still queued.
     *
     * @param uiPoster queues a runnable for the UI thread and returns {@code false} when there is no UI left,
     *     not {@code null}
     * @param question asks the user, on the UI thread, not {@code null}
     * @param cancelled tells whether the answer is no longer needed, not {@code null}
     * @return {@code true} only when the user answered yes
     */
    static boolean ask(Predicate<Runnable> uiPoster, BooleanSupplier question, BooleanSupplier cancelled)
    {
        CompletableFuture<Boolean> answer = new CompletableFuture<>();
        boolean posted = uiPoster.test(() ->
        {
            try
            {
                answer.complete(Boolean.valueOf(!cancelled.getAsBoolean() && question.getAsBoolean()));
            }
            finally
            {
                // Has an effect only when the question itself failed.
                answer.complete(Boolean.FALSE);
            }
        });
        if (!posted)
        {
            return false;
        }
        while (!cancelled.getAsBoolean())
        {
            try
            {
                return answer.get(POLL_MILLIS, TimeUnit.MILLISECONDS).booleanValue();
            }
            catch (TimeoutException e)
            {
                // Not answered yet: check for cancellation and keep waiting.
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                return false;
            }
            catch (ExecutionException e)
            {
                return false;
            }
        }
        return false;
    }
}
