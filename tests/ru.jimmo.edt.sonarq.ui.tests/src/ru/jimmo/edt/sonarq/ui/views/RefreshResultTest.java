/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link RefreshResult}. */
public class RefreshResultTest
{
    /** A failure without a message used to pass for a success and crash the view on the missing snapshot. */
    @Test
    public void aFailureWithoutAMessageIsStillAFailure()
    {
        RefreshResult result = RefreshResult.error(null);
        assertTrue(result.isError());
        assertEquals(Messages.IssuesView_Status_UnexpectedError, result.errorMessage());
    }

    @Test
    public void aSuccessIsNotAnError()
    {
        assertFalse(RefreshResult.success(null, null, 1).isError());
    }
}
