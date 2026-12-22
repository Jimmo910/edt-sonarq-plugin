/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.osgi.util.NLS;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.IssueQuery;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.provider.BranchState;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link IssuesViewModel}: which issues are on screen and what the status line says about them. */
public class IssuesViewModelTest
{
    private static final Instant LOADED_AT = Instant.parse("2026-01-15T10:20:30Z");

    // Handles only: the model compares projects and reads their names, so they need not exist.
    private final IProject projectA = ResourcesPlugin.getWorkspace().getRoot().getProject("model-a");
    private final IProject projectB = ResourcesPlugin.getWorkspace().getRoot().getProject("model-b");
    private final IssuesViewModel model = new IssuesViewModel();

    @Before
    public void setUp()
    {
        model.select(projectA);
    }

    private static LoadedIssues issuesOf(IProject project)
    {
        SonarIssue issue = new SonarIssue("k1", "bsl:MethodSize", SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL,
            "key:conf/src/Module.bsl", "message", 5);
        return new LoadedIssues(project, "key", "conf", false,
            new IssueSnapshot(new IssueQuery("key", "main"), List.of(issue), 1, LOADED_AT),
            new BranchState("main", "main", false, true));
    }

    private void load()
    {
        model.refreshStarted();
        model.refreshLoaded(issuesOf(projectA));
    }

    private static String outdated(String reason)
    {
        return NLS.bind(Messages.IssuesView_Status_Outdated,
            IssuesViewModel.loadedAt(LOADED_AT, LocalDate.now(), ZoneId.systemDefault()), reason);
    }

    /** An issue is resolved with the key and prefix it was loaded with, against the project it was loaded for. */
    @Test
    public void loadedIssuesCarryTheirOwnProjectAndMapping()
    {
        load();

        LoadedIssues loaded = model.loaded();
        assertEquals(projectA, loaded.project());
        assertEquals("src/Module.bsl", loaded.relativePathOf(loaded.snapshot().issues().get(0)));
        assertEquals("src/Module.bsl", loaded.entries().get(0).relativePath());
    }

    /** The defect: project B was not configured, and A's issues stayed on screen bound to B. */
    @Test
    public void selectingAnotherProjectDropsTheIssuesAtOnce()
    {
        load();

        assertTrue(model.select(projectB));

        assertNull(model.loaded());
        model.notConfigured();
        assertEquals(Messages.IssuesView_Status_NotConfigured, model.text());
    }

    @Test
    public void aFailedLoadOfAnotherProjectLeavesNoIssues()
    {
        load();
        model.select(projectB);
        model.refreshStarted();
        model.refreshFailed("boom");

        assertNull(model.loaded());
        assertEquals(NLS.bind(Messages.IssuesView_Status_Error, "boom"), model.text());
    }

    @Test
    public void selectingTheSameProjectKeepsTheIssues()
    {
        load();
        LoadedIssues before = model.loaded();

        assertFalse(model.select(projectA));

        assertSame(before, model.loaded());
    }

    @Test
    public void anErrorKeepsTheListAndCallsItOutdated()
    {
        load();
        model.refreshStarted();
        model.refreshFailed("boom\ndetails");

        assertEquals(projectA, model.loaded().project());
        assertEquals(outdated(NLS.bind(Messages.IssuesView_Status_Error, "boom")), model.text());
        assertEquals("boom\ndetails", model.errorDetails());
        assertEquals("boom\ndetails", model.tooltip());
    }

    @Test
    public void lostSettingsAlsoLeaveAnOutdatedList()
    {
        load();
        model.notConfigured();

        assertEquals(outdated(Messages.IssuesView_Status_NotConfigured), model.text());
    }

    /** "Loaded at 10:20" would mislead for a list left over from yesterday. */
    @Test
    public void theLoadTimeCarriesTheDateUnlessItIsToday()
    {
        assertEquals("10:20:30",
            IssuesViewModel.loadedAt(LOADED_AT, LocalDate.of(2026, 1, 15), ZoneOffset.UTC));
        assertEquals("15.01.2026 10:20:30",
            IssuesViewModel.loadedAt(LOADED_AT, LocalDate.of(2026, 1, 16), ZoneOffset.UTC));
    }

    @Test
    public void cancellingTheFirstRefreshSaysSo()
    {
        model.refreshStarted();
        assertTrue(model.refreshing());
        model.refreshCancelled();

        assertFalse(model.refreshing());
        assertEquals(Messages.IssuesView_Status_Cancelled, model.text());
    }

    @Test
    public void cancellingALaterRefreshRestoresTheLoadedStatus()
    {
        load();
        String before = model.text();
        model.refreshStarted();
        assertEquals(Messages.IssuesView_Status_Running, model.text());
        model.refreshCancelled();

        assertEquals(before, model.text());
    }

    /** A suppression makes the running refresh worthless, and nobody will report its end. */
    @Test
    public void anEditDuringARefreshEndsTheRunningStatus()
    {
        load();
        model.refreshStarted();
        model.snapshotEdited(model.loaded().snapshot());

        assertFalse(model.refreshing());
        assertFalse(model.text(), model.text().contains(Messages.IssuesView_Status_Running));
    }

    @Test
    public void localPhasesReplaceEachOther()
    {
        model.refreshStarted();
        model.refreshPhase(Messages.BslInstaller_Downloading);
        assertTrue(model.text().contains(Messages.BslInstaller_Downloading));
        model.refreshPhase(Messages.LocalProgress_Analyzing);

        assertEquals(Messages.LocalProgress_Task + ": " + Messages.LocalProgress_Analyzing, model.text());

        model.refreshStarted();
        assertEquals("a new run starts without the old phase", Messages.IssuesView_Status_Running, model.text());
    }

    @Test
    public void aRefreshDoesNotHideTheRunningAnalysis()
    {
        model.analysisStarted(projectA);
        model.analysisReported(Messages.Analysis_ScannerRunning);
        load();

        assertTrue(model.text(), model.text().startsWith(Messages.Analysis_ScannerRunning));
        assertEquals(model.text(), model.tooltip());
    }

    @Test
    public void theOutcomeOfAnAnalysisStaysUntilTheNextRefresh()
    {
        model.analysisStarted(projectA);
        model.analysisReported(Messages.Analysis_Cancelled);
        model.analysisFinished();
        assertTrue(model.text(), model.text().startsWith(Messages.Analysis_Cancelled));

        model.refreshStarted();

        assertEquals(Messages.IssuesView_Status_Running, model.text());
    }

    @Test
    public void anAnalysisOfAnotherProjectIsNamed()
    {
        model.analysisStarted(projectA);
        model.analysisReported(Messages.Analysis_ScannerRunning);
        model.select(projectB);

        assertTrue(model.text(), model.text().startsWith("model-a: " + Messages.Analysis_ScannerRunning));
    }

    private String failRefresh()
    {
        model.refreshStarted();
        model.refreshFailed("boom");
        return outdated(NLS.bind(Messages.IssuesView_Status_Error, "boom"));
    }

    @Test
    public void cancellingARetryLeavesTheListOutdated()
    {
        load();
        String outdated = failRefresh();
        model.refreshStarted();
        assertEquals(Messages.IssuesView_Status_Running, model.text());
        assertNull("the details belong to the outcome, not to a running refresh", model.errorDetails());
        model.refreshCancelled();

        assertEquals(outdated, model.text());
        assertEquals("boom", model.errorDetails());
    }

    @Test
    public void aSuppressionDuringARetryLeavesTheListOutdated()
    {
        load();
        String outdated = failRefresh();
        model.refreshStarted();
        model.snapshotEdited(model.loaded().snapshot());

        assertFalse(model.refreshing());
        assertEquals(outdated, model.text());
    }

    @Test
    public void onlyASuccessfulLoadMakesTheListCurrentAgain()
    {
        load();
        String current = model.text();
        failRefresh();
        load();

        assertEquals(current, model.text());
        assertNull(model.errorDetails());
    }
}
