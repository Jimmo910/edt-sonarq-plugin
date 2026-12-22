/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.state.Completeness;

/** Tests for {@link IssueListLoader}. */
public class IssueListLoaderTest
{
    private static final AnalysedScope MAIN = AnalysedScope.ofBranch(StubProject.KEY, "main");

    private StubProject project;

    private final NullProgressMonitor monitor = new NullProgressMonitor();

    @Before
    public void setUp() throws IOException
    {
        project = new StubProject();
    }

    @After
    public void tearDown()
    {
        project.close();
    }

    private LoadedList load() throws SonarServerException
    {
        return new IssueListLoader(project.client, monitor, LoadProgress.NONE).load(MAIN);
    }

    private static List<String> keys(LoadedList list)
    {
        return list.issues().stream().map(SonarIssue::key).toList();
    }

    private static void assertAllOnce(LoadedList list, int count)
    {
        assertEquals(Completeness.COMPLETE, list.completeness());
        assertEquals(count, list.total());
        assertEquals(count, list.issues().size());
        assertEquals(count, new HashSet<>(keys(list)).size());
    }

    @Test
    public void anEmptyListIsComplete() throws Exception
    {
        assertAllOnce(load(), 0);
    }

    @Test
    public void pagesAreReadThreeAtATimeAndStayInOrder() throws Exception
    {
        project.add(3_250, "MAJOR", "BUG", "bsl:A", "src/A");
        project.pauseMillis = 50;
        LoadedList list = load();
        assertAllOnce(list, 3_250);
        assertEquals(project.items.stream().map(StubProject.Item::key).toList(), keys(list));
        assertEquals(7, project.requests("/api/issues/search"));
        assertTrue("parallel: " + project.mostParallel, project.mostParallel.get() <= 3);
        assertTrue("parallel: " + project.mostParallel, project.mostParallel.get() > 1);
    }

    @Test
    public void exactlyTheLimitIsNotSplit() throws Exception
    {
        project.add(10_000, "MAJOR", "BUG", "bsl:A", "src/A");
        assertAllOnce(load(), 10_000);
        assertEquals(20, project.requests("/api/issues/search"));
    }

    @Test
    public void moreThanTheLimitIsSplitBySeverity() throws Exception
    {
        project.add(6_000, "MAJOR", "BUG", "bsl:A", "src/A");
        project.add(6_000, "MINOR", "BUG", "bsl:B", "src/A");
        assertAllOnce(load(), 12_000);
        assertEquals("the first page, and 12 pages of each part", 25, project.requests("/api/issues/search"));
    }

    @Test
    public void largePartsAreSplitByTypeRuleAndDirectory() throws Exception
    {
        project.add(6_000, "MAJOR", "BUG", "bsl:A", "src/A");
        project.add(6_000, "MAJOR", "CODE_SMELL", "bsl:B", "src/A");
        project.add(6_000, "MAJOR", "CODE_SMELL", "bsl:C", "src/A");
        project.add(6_000, "MAJOR", "CODE_SMELL", "bsl:C", "src/B");
        project.add(10, "INFO", "BUG", "bsl:A", "src/B");
        LoadedList list = load();
        assertAllOnce(list, 24_010);
        assertEquals("the order does not depend on timing", keys(list), keys(load()));
    }

    @Test
    public void whatNoFacetReachesIsTruncated() throws Exception
    {
        project.add(12_000, "MAJOR", "BUG", "bsl:A", "src/A");
        LoadedList list = load();
        assertEquals(Completeness.TRUNCATED, list.completeness());
        assertEquals(10_000, list.issues().size());
        assertEquals(12_000, list.total());
        assertEquals(null, list.failure());
    }

    @Test
    public void valuesTheServerDoesNotCountAreTruncated() throws Exception
    {
        for (int i = 0; i < 24; i++)
        {
            project.add(500, "MAJOR", "BUG", "bsl:A", "src/" + (char)('a' + i));
        }
        project.facetLimit = 2;
        LoadedList list = load();
        assertEquals(Completeness.TRUNCATED, list.completeness());
        assertEquals(new HashSet<>(keys(list)).size(), list.issues().size());
        assertTrue(list.issues().size() >= 10_000);
    }

    @Test
    public void aFailedPageMakesTheListPartial() throws Exception
    {
        project.add(2_000, "MAJOR", "BUG", "bsl:A", "src/A");
        project.failingPage = 3;
        LoadedList list = load();
        assertEquals(Completeness.PARTIAL, list.completeness());
        assertEquals(FailureKind.SERVER_ERROR, list.failure());
        assertTrue(list.issues().size() < 2_000);
    }

    @Test
    public void aListThatGrowsWhileItIsReadIsReadAgain() throws Exception
    {
        project.add(1_000, "MAJOR", "BUG", "bsl:A", "src/A");
        project.beforePage2 = () ->
        {
            project.beforePage2 = () ->
            {
            };
            project.add(1, "MAJOR", "BUG", "bsl:A", "src/A");
        };
        assertAllOnce(load(), 1_001);
        assertEquals("2 pages, then 3", 5, project.requests("/api/issues/search"));
    }

    @Test
    public void aListThatKeepsGrowingIsPartial() throws Exception
    {
        project.add(600, "MAJOR", "BUG", "bsl:A", "src/A");
        project.beforePage2 = () -> project.add(1, "MAJOR", "BUG", "bsl:A", "src/A");
        LoadedList list = load();
        assertEquals(Completeness.PARTIAL, list.completeness());
        assertEquals(null, list.failure());
        assertEquals("read once more, not forever", 4, project.requests("/api/issues/search"));
    }

    @Test
    public void aFailedFirstPageIsAFailure()
    {
        project.failingPage = 1;
        assertEquals(FailureKind.SERVER_ERROR,
            assertThrows(SonarServerException.class, this::load).getKind());
    }

    @Test
    public void closedIssuesAreLeftOut() throws Exception
    {
        project.add(3, "MAJOR", "BUG", "bsl:A", "src/A");
        project.issueFields = ",\"issueStatus\":\"ACCEPTED\"";
        assertAllOnce(load(), 0);
    }

    @Test
    public void progressGoesUpToTheTotal() throws Exception
    {
        project.add(1_200, "MAJOR", "BUG", "bsl:A", "src/A");
        List<Integer> steps = new ArrayList<>();
        new IssueListLoader(project.client, monitor, (loaded, total) ->
        {
            assertEquals(1_200, total);
            steps.add(loaded);
        }).load(MAIN);
        assertEquals(3, steps.size());
        assertEquals(Integer.valueOf(500), steps.get(0));
        assertEquals(Integer.valueOf(1_200), steps.get(2));
    }

    @Test(timeout = 20_000)
    public void cancellingStopsTheRunningRequests()
    {
        project.add(5_000, "MAJOR", "BUG", "bsl:A", "src/A");
        LoadProgress cancelAfterTheFirstPage = (loaded, total) ->
        {
            project.pauseMillis = 60_000;
            Thread.ofVirtual().start(() ->
            {
                while (project.parallel.get() == 0)
                {
                    Thread.onSpinWait();
                }
                monitor.setCanceled(true);
            });
        };
        assertThrows(OperationCanceledException.class,
            () -> new IssueListLoader(project.client, monitor, cancelAfterTheFirstPage).load(MAIN));
    }
}
