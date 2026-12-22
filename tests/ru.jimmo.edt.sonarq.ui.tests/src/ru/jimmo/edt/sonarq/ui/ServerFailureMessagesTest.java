/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;

/** Tests for {@link ServerFailureMessages}. */
public class ServerFailureMessagesTest
{
    @Test
    public void everyKindHasItsOwnHeadlineAndKeepsTheTechnicalDetail()
    {
        Set<String> headlines = new HashSet<>();
        for (FailureKind kind : FailureKind.values())
        {
            SonarServerException e = new SonarServerException(kind, "technical detail", null);
            String headline = ServerFailureMessages.headline(e);
            assertTrue(kind + " shares its headline with another kind", headlines.add(headline));
            String message = ServerFailureMessages.describe(e);
            assertEquals(headline, message.lines().findFirst().orElse(""));
            assertTrue(message.endsWith("technical detail"));
            assertEquals(kind != FailureKind.OTHER, message.lines().count() == 2);
        }
    }

    @Test
    public void theStatusCodeIsShown()
    {
        for (int status : new int[] { 400, 401, 403, 404, 429, 500 })
        {
            String headline = ServerFailureMessages.headline(new SonarServerException(status, "x"));
            assertTrue(headline, headline.contains(String.valueOf(status)));
        }
    }

    @Test
    public void aLocalAnalysisFailureKeepsItsOwnText()
    {
        SonarServerException e = new SonarServerException("first\nsecond", new IOException("cause"));
        assertEquals("first\nsecond", ServerFailureMessages.describe(e));
        assertFalse(ServerFailureMessages.describe(e).contains("cause"));
    }
}
