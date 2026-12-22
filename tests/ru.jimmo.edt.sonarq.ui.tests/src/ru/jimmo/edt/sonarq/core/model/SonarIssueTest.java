/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Tests for {@link SonarIssue}. */
public class SonarIssueTest
{
    private static final SonarIssue ISSUE = new SonarIssue("k1", "bsl:MagicNumber", SonarSeverity.MAJOR,
        SonarIssueType.CODE_SMELL, "demo:src/A.bsl", "Fix it", 4);

    @Test
    public void issueWithoutLocationHasNoRangeAndNoHash()
    {
        assertNull(ISSUE.range());
        assertEquals(SonarIssue.NO_HASH, ISSUE.lineHash());
        assertEquals(SonarIssue.NO_HASH, ISSUE.withLocation(null, null).lineHash());
    }
}
