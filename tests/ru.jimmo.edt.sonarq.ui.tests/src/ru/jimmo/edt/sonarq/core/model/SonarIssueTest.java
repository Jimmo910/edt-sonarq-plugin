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

    @Test
    public void rangeMovesWithTheLine()
    {
        SonarIssue located = ISSUE.withLocation(new TextRange(4, 2, 5, 7), "hash");

        assertEquals(new TextRange(6, 2, 7, 7), located.withLine(6).range());
        assertEquals("hash", located.withLine(6).lineHash());
        assertEquals(located.range(), located.withAnchor("anchor").range());
    }
}
