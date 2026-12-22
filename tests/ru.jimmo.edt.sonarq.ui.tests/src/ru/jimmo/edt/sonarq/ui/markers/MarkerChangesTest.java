/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.Test;

/** Tests for {@link MarkerChanges}. */
public class MarkerChangesTest
{
    @Test
    public void equalMarkersAreLeftAlone()
    {
        assertTrue(MarkerChanges.between(Map.of(1L, marker("a", 5), 2L, marker("b", 6)),
            List.of(marker("b", 6), marker("a", 5))).isEmpty());
    }

    @Test
    public void changesOnlyWhatDiffers()
    {
        MarkerChanges changes = MarkerChanges.between(
            Map.of(1L, marker("same", 1), 2L, marker("moved", 2), 3L, marker("gone", 3)),
            List.of(marker("same", 1), marker("moved", 20), marker("new", 4)));

        assertEquals(List.of(marker("new", 4)), changes.created());
        assertEquals(Map.of(2L, marker("moved", 20)), changes.updated());
        assertEquals(List.of(3L), changes.deleted());
    }

    @Test
    public void issuesWithOneKeyAreTakenOneByOne()
    {
        MarkerChanges changes = MarkerChanges.between(Map.of(1L, marker("k", 1), 2L, marker("k", 2)),
            List.of(marker("k", 9), marker("k", 1), marker("k", 8)));

        assertEquals(Map.of(2L, marker("k", 9)), changes.updated());
        assertEquals(List.of(marker("k", 8)), changes.created());
        assertTrue(changes.deleted().isEmpty());
    }

    @Test
    public void surplusEqualMarkersAreDeleted()
    {
        MarkerChanges changes = MarkerChanges.between(Map.of(1L, marker("k", 1), 2L, marker("k", 1)),
            List.of(marker("k", 1)));

        assertEquals(1, changes.deleted().size());
        assertTrue(changes.created().isEmpty() && changes.updated().isEmpty());
    }

    private static Map<String, Object> marker(String key, int line)
    {
        return Map.of(IssueMarkers.ATTR_ISSUE_KEY, key, "lineNumber", line);
    }
}
