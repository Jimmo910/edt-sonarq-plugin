/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import org.junit.Test;

/** Tests for {@link UiQuestion}: a job asking the user must always get an answer. */
public class UiQuestionTest
{
    private static final Predicate<Runnable> INLINE_UI = work ->
    {
        work.run();
        return true;
    };

    @Test
    public void theAnswerIsPassedOn()
    {
        assertTrue(UiQuestion.ask(INLINE_UI, () -> true, () -> false));
        assertFalse(UiQuestion.ask(INLINE_UI, () -> false, () -> false));
    }

    @Test
    public void aDisposedDisplayMeansNo()
    {
        assertFalse(UiQuestion.ask(work -> false, () -> true, () -> false));
    }

    /** The view closes while the question is still queued: its job is cancelled and must not wait forever. */
    @Test(timeout = 10_000)
    public void cancellationEndsTheWaitForAQuestionThatNeverRuns()
    {
        AtomicBoolean cancelled = new AtomicBoolean();

        assertFalse(UiQuestion.ask(work ->
        {
            cancelled.set(true);
            return true;
        }, () -> true, cancelled::get));
    }

    /** A question that is no longer needed is not shown. */
    @Test
    public void aCancelledQuestionIsNotAsked()
    {
        AtomicBoolean asked = new AtomicBoolean();

        assertFalse(UiQuestion.ask(INLINE_UI, () ->
        {
            asked.set(true);
            return true;
        }, () -> true));

        assertFalse(asked.get());
    }
}
