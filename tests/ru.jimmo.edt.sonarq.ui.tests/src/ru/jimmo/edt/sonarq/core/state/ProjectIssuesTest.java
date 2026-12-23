/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.AnalysedFile;
import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.LiveAnalysis;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.MergeCase;
import ru.jimmo.edt.sonarq.core.merge.SeverityCounts;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Tests for {@link ProjectIssues}; see {@link MergeCase} for the notation of the issues. */
public class ProjectIssuesTest
{
    private static final String A = "src/A.bsl";

    private static final String B = "src/B.bsl";

    private static final String MAGIC = MergeCase.MAGIC;

    private static final List<String> OLD = List.of("Процедура Первая()", "    Порог = 5;", "КонецПроцедуры");

    private static final List<String> FIXED = List.of("Процедура Первая()", "    Порог = Предел();",
        "КонецПроцедуры");

    private static final List<String> SHIFTED = List.of("// Пороги", "Процедура Первая()", "    Порог = 5;",
        "КонецПроцедуры");

    private ProjectIssues issues;

    @Before
    public void setUp()
    {
        issues = new ProjectIssues(Runnable::run);
        issues.bind(new IssueMapping("demo", ""));
    }

    private static SonarIssue issue(String key, String path, int line)
    {
        return issue(key, path, line, SonarSeverity.MAJOR);
    }

    private static SonarIssue issue(String key, String path, int line, SonarSeverity severity)
    {
        return new SonarIssue(key, MAGIC, severity, SonarIssueType.CODE_SMELL,
            path.isEmpty() ? "demo" : "demo:" + path, "Fix " + MAGIC, line);
    }

    private static ServerIssues result(String source, String analysisId, Completeness completeness,
        SonarIssue... found)
    {
        return withHotspots(source, analysisId, completeness, Completeness.COMPLETE, found);
    }

    private static ServerIssues withHotspots(String source, String analysisId, Completeness completeness,
        Completeness hotspots, SonarIssue... found)
    {
        return new ServerIssues(source, analysisId, null, List.of(found), completeness, hotspots, Map.of(),
            found.length, Instant.EPOCH);
    }

    private static SonarIssue hotspot(String key, String path)
    {
        return new SonarIssue(key, "bsl:Hotspot", SonarSeverity.MAJOR, SonarIssueType.SECURITY_HOTSPOT,
            "demo:" + path, "Review", 3);
    }

    private static ServerIssues complete(SonarIssue... found)
    {
        return result("main", "r1", Completeness.COMPLETE, found);
    }

    private Acceptance load(Layer layer, ServerIssues result)
    {
        return issues.acceptRefresh(issues.startRefresh(layer), result);
    }

    /** Adds a changed file with the results of both texts. */
    private FileTicket change(String path, List<String> lines, LiveAnalysis old, LiveAnalysis current)
    {
        FileTicket ticket = issues.textChanged(path, MergeCase.text(lines), null);
        assertEquals(Acceptance.ACCEPTED,
            issues.acceptAnalysed(ticket, Layer.BASELINE, AnalysedFile.analysed(path, "r1", old)));
        assertEquals(Acceptance.ACCEPTED, issues.acceptLive(ticket, current));
        return ticket;
    }

    private String shown(String path)
    {
        FileIssues file = issues.merged().files().get(path);
        return file != null ? MergeCase.describe(file) : null;
    }

    // Order and validity of results

    @Test
    public void refreshResultsArrivingInTheWrongOrder()
    {
        RefreshTicket first = issues.startRefresh(Layer.BASELINE);
        RefreshTicket second = issues.startRefresh(Layer.BASELINE);

        assertEquals(Acceptance.ACCEPTED, issues.acceptRefresh(second, complete(issue("new", A, 2))));
        assertEquals(Acceptance.OUTDATED, issues.acceptRefresh(first, complete(issue("old", A, 2))));
        assertEquals(Acceptance.OUTDATED, issues.failRefresh(first));

        assertEquals("new@2*", shown(A));
        assertFalse(issues.merged().baseline().stale());
    }

    @Test
    public void liveResultsArrivingInTheWrongOrder()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        FileTicket first = issues.textChanged(A, MergeCase.text(FIXED), null);
        FileTicket second = issues.textChanged(A, MergeCase.text(SHIFTED), null);
        issues.acceptAnalysed(first, Layer.BASELINE,
            AnalysedFile.analysed(A, "r1", MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2))));

        assertEquals(Acceptance.ACCEPTED,
            issues.acceptLive(second, MergeCase.analysis(SHIFTED, MergeCase.live(MAGIC, 3))));
        assertEquals(Acceptance.OUTDATED, issues.acceptLive(first, MergeCase.analysis(FIXED)));
        assertEquals(Acceptance.OUTDATED, issues.failLive(first));

        assertEquals("k1@3", shown(A));
        assertEquals(LiveState.COMPLETE, issues.merged().files().get(A).liveState());
    }

    @Test
    public void resultForAClosedOrReopenedDocumentIsDropped()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        FileTicket closed = issues.textChanged(A, MergeCase.text(FIXED), null);
        issues.closeFile(A);
        assertEquals(Acceptance.OUTDATED, issues.acceptLive(closed, MergeCase.analysis(FIXED)));
        assertEquals("k1@2*", shown(A));

        FileTicket reopened = issues.textChanged(A, MergeCase.text(FIXED), null);
        assertEquals("the stamp is the same, the lifetime is not", closed.stamp(), reopened.stamp());
        assertEquals(Acceptance.OUTDATED, issues.acceptLive(closed, MergeCase.analysis(FIXED)));
        assertEquals(LiveState.PENDING, issues.merged().files().get(A).liveState());
    }

    @Test
    public void resultOfAnotherEngineCheckoutOrBindingIsDropped()
    {
        RefreshTicket refresh = issues.startRefresh(Layer.BASELINE);
        FileTicket ticket = issues.textChanged(A, MergeCase.text(OLD), null);

        issues.engineChanged();
        assertEquals(Acceptance.OUTDATED, issues.acceptLive(ticket, MergeCase.analysis(OLD)));
        ticket = issues.ticketOf(A).orElseThrow();
        assertEquals(Acceptance.ACCEPTED, issues.acceptLive(ticket, MergeCase.analysis(OLD)));

        issues.checkoutChanged();
        assertEquals(Acceptance.OUTDATED, issues.acceptRefresh(refresh, complete()));
        assertTrue(issues.ticketOf(A).isEmpty());

        refresh = issues.startRefresh(Layer.BASELINE);
        issues.bind(new IssueMapping("other", ""));
        assertEquals(Acceptance.OUTDATED, issues.acceptRefresh(refresh, complete()));
    }

    // Completeness

    @Test
    public void incompleteOrFailedRefreshNeverReplacesACompleteOne()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2), issue("k2", B, 2)));

        assertEquals(Acceptance.KEPT_CURRENT,
            load(Layer.BASELINE, result("main", "r2", Completeness.TRUNCATED, issue("k1", A, 2))));
        assertEquals("k2@2*", shown(B));
        assertTrue(issues.merged().baseline().stale());
        assertEquals("r1", issues.merged().baseline().analysisId());

        load(Layer.BASELINE, complete(issue("k2", B, 2)));
        assertFalse(issues.merged().baseline().stale());
        issues.failRefresh(issues.startRefresh(Layer.BASELINE));
        assertEquals("k2@2*", shown(B));
        assertTrue(issues.merged().baseline().stale());
    }

    @Test
    public void truncatedListIsReplacedByATruncatedButNotByAPartialOne()
    {
        load(Layer.BASELINE, result("main", "r1", Completeness.TRUNCATED, issue("k1", A, 2)));

        assertEquals(Acceptance.KEPT_CURRENT, load(Layer.BASELINE, result("main", "r2", Completeness.PARTIAL)));
        assertEquals(Acceptance.ACCEPTED,
            load(Layer.BASELINE, result("main", "r2", Completeness.TRUNCATED, issue("k2", A, 2))));
        assertEquals("the missing issue is not proven to be resolved", "k2@2* k1@2*~", shown(A));
        assertEquals(Completeness.TRUNCATED, issues.merged().baseline().completeness());
    }

    /** Every check is a source of its own, and the store says what its limit left out. */
    @Test
    public void aLimitedCheckReplacesTheOneBeforeIt()
    {
        load(Layer.BASELINE, cut("r1", Map.of(SonarSeverity.MINOR, 5), issue("n1", A, 2, SonarSeverity.MINOR)));
        assertTrue(issues.merged().baseline().lacks(SonarSeverity.MINOR));
        assertFalse(issues.merged().baseline().lacks(SonarSeverity.MAJOR));

        assertEquals(Acceptance.ACCEPTED, load(Layer.BASELINE,
            cut("r2", Map.of(SonarSeverity.MINOR, 6), issue("c1", A, 1, SonarSeverity.CRITICAL))));

        assertEquals("c1@1*", shown(A));
        assertEquals(List.of(), issues.merged().files().get(A).hidden());
        LayerStatus status = issues.merged().baseline();
        assertEquals(1, status.loaded());
        assertEquals(7, status.serverTotal());
        assertEquals(Map.of(SonarSeverity.MINOR, 6), status.leftOut());
    }

    @Test
    public void whatALimitLeftOutStillCountsWhenFilesAreDropped()
    {
        load(Layer.BASELINE, cut("r1", Map.of(SonarSeverity.MINOR, 5), issue("k1", A, 2), issue("k2", B, 2)));
        issues.retain(Layer.BASELINE, A::equals);
        LayerStatus status = issues.merged().baseline();
        assertEquals(1, status.loaded());
        assertEquals(7, status.serverTotal());
        assertTrue(status.lacks(SonarSeverity.MINOR));
    }

    /** The user knows how many issues were left out; those of an unchanged module are no news, whatever they are. */
    @Test
    public void openingAnUnchangedModuleAddsNothingToALimitedCheck()
    {
        load(Layer.BASELINE, cut("r1", Map.of(SonarSeverity.MINOR, 5), issue("k1", A, 2)));
        LiveAnalysis found = MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2), MergeCase.live(MergeCase.UNUSED, 1),
            issue("", A, 3, SonarSeverity.MINOR));
        change(A, OLD, found, found);
        assertEquals("k1@2", shown(A));

        List<String> longer = new ArrayList<>(OLD);
        longer.add(0, "Лимит = 7;");
        issues.acceptLive(issues.textChanged(A, MergeCase.text(longer), null),
            MergeCase.analysis(longer, issue("", A, 1, SonarSeverity.MINOR), MergeCase.live(MAGIC, 3),
                MergeCase.live(MergeCase.UNUSED, 2), issue("", A, 4, SonarSeverity.MINOR)));
        assertEquals("a new line is another matter", "+MagicNumber@1 k1@3", shown(A));
    }

    /** Nobody knows what a server left out. */
    @Test
    public void aListTheServerCutProvesNothing()
    {
        load(Layer.BASELINE, result("main", "r1", Completeness.TRUNCATED, issue("k1", A, 2)));
        LiveAnalysis found =
            MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2), MergeCase.live(MergeCase.UNUSED, 1));
        change(A, OLD, found, found);
        assertEquals("?UnusedLocalVariable@1 k1@2", shown(A));
    }

    private static ServerIssues cut(String analysisId, Map<SonarSeverity, Integer> leftOut, SonarIssue... found)
    {
        int total = found.length + leftOut.values().stream().mapToInt(Integer::intValue).sum();
        return new ServerIssues("check " + analysisId, analysisId, null, List.of(found), Completeness.TRUNCATED,
            Completeness.COMPLETE, Map.of(), total, Instant.EPOCH, leftOut);
    }

    @Test
    public void partialRefreshKeepsEarlierIssuesUntilACompleteOne()
    {
        load(Layer.BASELINE, result("main", "r1", Completeness.PARTIAL, issue("k1", A, 2), issue("k3", B, 2),
            issue("p1", "", 0)));

        assertEquals(Acceptance.ACCEPTED,
            load(Layer.BASELINE, result("main", "r1", Completeness.PARTIAL, issue("k2", A, 2))));
        assertEquals("k2@2* k1@2*~", shown(A));
        assertEquals("k3@2*~", shown(B));
        assertEquals("p1@project~", MergeCase.describe(issues.merged().withoutFile()));

        load(Layer.BASELINE, complete(issue("k2", A, 2)));
        assertEquals("k2@2*", shown(A));
        assertNull(shown(B));
        assertEquals(List.of(), issues.merged().withoutFile());
    }

    @Test
    public void completeListThatTheProjectOutgrewIsReplacedByATruncatedOne()
    {
        ServerIssues truncated = result("main", "r2", Completeness.TRUNCATED, issue("k1", A, 2));
        load(Layer.BASELINE, complete(issue("k1", A, 2), issue("k2", B, 2)));
        assertEquals(Acceptance.KEPT_CURRENT, load(Layer.BASELINE, truncated));
        assertEquals("nothing newer to gain", Acceptance.KEPT_CURRENT,
            load(Layer.BASELINE, result("main", "r1", Completeness.TRUNCATED, issue("k1", A, 2))));

        assertEquals(Acceptance.ACCEPTED, load(Layer.BASELINE, truncated));

        assertEquals("k1@2*", shown(A));
        assertEquals("k2@2*~", shown(B));
        LayerStatus status = issues.merged().baseline();
        assertEquals(Completeness.TRUNCATED, status.completeness());
        assertEquals("r2", status.analysisId());
        assertFalse(status.stale());
    }

    @Test
    public void completeListStaleForAnotherReasonIsNotReplacedByATruncatedOne()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        issues.failRefresh(issues.startRefresh(Layer.BASELINE));
        load(Layer.BASELINE, result("main", "r2", Completeness.PARTIAL));

        assertEquals(Acceptance.KEPT_CURRENT, load(Layer.BASELINE, result("main", "r2", Completeness.TRUNCATED)));
        assertEquals("k1@2*", shown(A));
    }

    @Test
    public void hotspotsThatCannotBeReadStayAsStaleOnes()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2), hotspot("h1", A), hotspot("h2", B)));

        assertEquals("refused", Acceptance.ACCEPTED,
            load(Layer.BASELINE, withHotspots("main", "r2", Completeness.COMPLETE, null, issue("k2", A, 2))));
        assertEquals("k2@2* h1@3*~", shown(A));
        LayerStatus status = issues.merged().baseline();
        assertEquals(Completeness.COMPLETE, status.completeness());
        assertEquals(Completeness.PARTIAL, status.hotspots());
        assertFalse(status.stale());
        assertEquals(1, status.loaded());

        assertEquals("failed after the first page", Acceptance.ACCEPTED, load(Layer.BASELINE,
            withHotspots("main", "r3", Completeness.COMPLETE, Completeness.PARTIAL, hotspot("h2", B))));
        assertEquals("h1@3*~", shown(A));
        assertEquals("h2@3*", shown(B));

        load(Layer.BASELINE, complete(hotspot("h2", B)));
        assertNull(shown(A));
        assertEquals("h2@3*", shown(B));
    }

    @Test
    public void readHotspotsReplaceTheEarlierOnesOfAnIncompleteList()
    {
        load(Layer.BASELINE,
            result("main", "r1", Completeness.PARTIAL, issue("k1", A, 2), hotspot("h1", A), hotspot("h2", A)));
        load(Layer.BASELINE, result("main", "r2", Completeness.PARTIAL, hotspot("h2", A)));
        assertEquals("k1@2*~ h2@3*", shown(A));
    }

    @Test
    public void aServerThatNeverGivesHotspotsHasNone()
    {
        load(Layer.BASELINE, withHotspots("main", "r1", Completeness.COMPLETE, null, issue("k1", A, 2)));
        load(Layer.BASELINE, withHotspots("main", "r2", Completeness.COMPLETE, null, issue("k1", A, 2)));
        assertEquals("k1@2*", shown(A));
        assertNull(issues.merged().baseline().hotspots());

        load(Layer.BASELINE, complete(hotspot("h1", A)));
        load(Layer.BASELINE, withHotspots("feature", "r3", Completeness.COMPLETE, null));
        assertNull("the hotspots of another branch are not taken over", shown(A));
    }

    @Test
    public void resultOfAnotherBranchReplacesEvenACompleteOne()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));

        assertEquals(Acceptance.ACCEPTED,
            load(Layer.BASELINE, result("feature", "r2", Completeness.TRUNCATED, issue("f1", B, 2))));
        assertNull(shown(A));
        assertEquals("f1@2*", shown(B));
    }

    // Local files

    @Test
    public void changedFileIsMergedAndClosedFileShowsReportedLinesAgain()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        change(A, FIXED, MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)), MergeCase.analysis(FIXED));
        assertEquals(" | hidden k1", shown(A));
        issues.closeFile(A);
        assertEquals("k1@2*", shown(A));
    }

    @Test
    public void engineChangeKeepsResultsAsStale()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        change(A, FIXED, MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)), MergeCase.analysis(FIXED));

        issues.engineChanged();

        assertEquals(" | hidden k1", shown(A));
        assertTrue(issues.merged().files().get(A).stale());
        assertEquals(LiveState.STALE, issues.merged().files().get(A).liveState());
    }

    @Test
    public void newRevisionNeedsTheNewAnalysedText()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        FileTicket ticket = change(A, FIXED, MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)),
            MergeCase.analysis(FIXED));

        load(Layer.BASELINE, result("main", "r2", Completeness.COMPLETE, issue("k1", A, 2)));

        assertEquals("nothing is removed by a comparison with another revision", "k1@2*", shown(A));
        assertEquals(LiveState.PENDING, issues.merged().files().get(A).liveState());
        assertEquals(Acceptance.OUTDATED, issues.acceptAnalysed(ticket, Layer.BASELINE,
            AnalysedFile.analysed(A, "r1", MergeCase.analysis(OLD))));
        assertEquals(Acceptance.ACCEPTED, issues.acceptAnalysed(ticket, Layer.BASELINE,
            AnalysedFile.analysed(A, "r2", MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)))));
        assertEquals(" | hidden k1", shown(A));
    }

    @Test
    public void renamedFileTakesItsIssuesAlong()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        issues.fileDeleted(A);
        assertEquals(" | hidden k1", shown(A));

        change(B, SHIFTED, MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)),
            MergeCase.analysis(SHIFTED, MergeCase.live(MAGIC, 3)));
        issues.acceptAnalysed(issues.ticketOf(B).orElseThrow(), Layer.BASELINE,
            AnalysedFile.analysed(A, "r1", MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2))));

        assertEquals("k1@3", shown(B));
        assertEquals("", shown(A));
        assertEquals(1, issues.merged().whole(ChangeScope.unknown()).counts().total());

        issues.closeFile(B);
        assertEquals(" | hidden k1", shown(A));
        assertNull(shown(B));
    }

    @Test
    public void aFileCreatedAgainHasNothingOfTheDeletedOne()
    {
        load(Layer.BASELINE, complete());
        FileTicket before = change(A, OLD, MergeCase.analysis(FIXED),
            MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)));
        assertEquals("+MagicNumber@2", shown(A));
        issues.fileDeleted(A);
        assertEquals("", shown(A));

        FileTicket created = issues.textChanged(A, MergeCase.text(SHIFTED), null);
        assertEquals("results of the deleted file are void", Acceptance.OUTDATED,
            issues.acceptAnalysed(before, Layer.BASELINE, AnalysedFile.unavailable(A, "r1")));
        issues.acceptAnalysed(created, Layer.BASELINE, AnalysedFile.unavailable(A, "r1"));
        issues.failLive(created);
        assertEquals("", shown(A));
        assertFalse(issues.merged().files().get(A).stale());
    }

    @Test
    public void aDeletedFileKeepsNoLiveResult()
    {
        WorkingFile file = WorkingFile.added(A, 1).withText(MergeCase.text(OLD), Set.of(2))
            .withLive(LiveState.COMPLETE, MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)));
        WorkingFile deleted = file.withoutText();
        assertTrue(deleted.deleted());
        assertNull(deleted.live());
        assertNull(deleted.liveChangedLines());
        assertEquals(LiveState.NOT_ANALYSED, deleted.liveState());
    }

    @Test
    public void newRevisionMayContainTheLocalRename()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        issues.fileDeleted(A);
        FileTicket renamed = issues.textChanged(B, MergeCase.text(OLD), null);
        issues.acceptAnalysed(renamed, Layer.BASELINE,
            AnalysedFile.withText(A, "r1", MergeCase.text(OLD), LiveState.FAILED));
        assertEquals("k1@2", shown(B));

        load(Layer.BASELINE, result("main", "r2", Completeness.COMPLETE, issue("k1", A, 2)));
        assertEquals("the server still has the old path", "k1@2*", shown(B));
        assertEquals("", shown(A));

        load(Layer.BASELINE, result("main", "r3", Completeness.COMPLETE, issue("k1", B, 2)));
        assertEquals("the server has the new path", "k1@2*", shown(B));
        assertEquals("", shown(A));

        issues.acceptAnalysed(renamed, Layer.BASELINE,
            AnalysedFile.withText(B, "r3", MergeCase.text(OLD), LiveState.FAILED));
        assertEquals("k1@2", shown(B));
        assertEquals("", shown(A));
    }

    @Test
    public void newFileAtTheOldPathOfARenamedFileKeepsItsOwnIssues()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        FileTicket renamed = issues.textChanged(B, MergeCase.text(OLD), null);
        issues.acceptAnalysed(renamed, Layer.BASELINE,
            AnalysedFile.withText(A, "r1", MergeCase.text(OLD), LiveState.FAILED));
        FileTicket recreated = issues.textChanged(A, MergeCase.text(OLD), null);
        issues.acceptAnalysed(recreated, Layer.BASELINE, AnalysedFile.absent(A, "r1"));
        issues.acceptLive(recreated, MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)));

        assertEquals("k1@2", shown(B));
        assertEquals("+MagicNumber@2", shown(A));

        load(Layer.BASELINE, result("main", "r2", Completeness.COMPLETE, issue("k1", A, 2)));
        assertEquals("until the new mapping arrives", "k1@2*", shown(B));
        assertEquals("+MagicNumber@2", shown(A));
    }

    @Test
    public void failedAnalysisDoesNotShowDiagnosticsFilteredBefore()
    {
        List<String> broken = List.of("Процедура Первая(", "    Порог = 6;", "КонецПроцедуры");
        load(Layer.BASELINE, complete());
        FileTicket ticket = issues.textChanged(A, MergeCase.text(OLD), Set.of(3));
        issues.acceptAnalysed(ticket, Layer.BASELINE, AnalysedFile.unavailable(A, "r1"));
        issues.acceptLive(ticket,
            MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2), MergeCase.live(MergeCase.SIZE, 3)));
        assertEquals("?MethodSize@3", shown(A));

        issues.failLive(issues.textChanged(A, MergeCase.text(broken), Set.of(1, 2, 3)));

        assertEquals("?MethodSize@3~", shown(A));
    }

    @Test
    public void mergeRequestIsAddedAndCleared()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        load(Layer.MERGE_REQUEST, result("MR 7", "h1", Completeness.COMPLETE, issue("m1", A, 2),
            issue("m2", B, 3)));
        assertEquals("k1@2*#m1", shown(A));
        assertEquals("m2@3*#m2", shown(B));
        assertTrue(issues.merged().mergeRequest().isLoaded());

        issues.clearMergeRequest();
        assertEquals("k1@2*", shown(A));
        assertNull(shown(B));
        assertFalse(issues.merged().mergeRequest().isLoaded());
    }

    @Test
    public void checkoutDropsLocalStateAndMarksTheBaselineStale()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        load(Layer.MERGE_REQUEST, result("MR 7", "h1", Completeness.COMPLETE, issue("m2", B, 3)));
        change(A, FIXED, MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)), MergeCase.analysis(FIXED));

        issues.checkoutChanged();

        assertEquals("k1@2*", shown(A));
        assertNull(shown(B));
        assertTrue(issues.merged().baseline().stale());
    }

    // Publication

    @Test
    public void onlyTouchedFilesAreMergedAgain()
    {
        List<SonarIssue> many = new ArrayList<>();
        for (int index = 0; index < 10_000; index++)
        {
            many.add(issue("k" + index, "src/M" + index / 10 + ".bsl", index % 10 + 1));
        }
        load(Layer.BASELINE, complete(many.toArray(SonarIssue[]::new)));
        ProjectIssuesSnapshot before = issues.merged();
        List<Set<String>> changes = new ArrayList<>();
        issues.addListener((snapshot, changed) -> changes.add(changed));

        issues.textChanged("src/M7.bsl", MergeCase.text(OLD), null);

        assertEquals(List.of(Set.of("src/M7.bsl")), changes);
        assertSame(before.files().get("src/M8.bsl"), issues.merged().files().get("src/M8.bsl"));
        assertNotSame(before.files().get("src/M7.bsl"), issues.merged().files().get("src/M7.bsl"));
        assertEquals(10_000, issues.merged().whole(ChangeScope.unknown()).counts().total());
        assertEquals("a published snapshot never changes", 1_000, before.files().size());
    }

    @Test
    public void changesMadeBeforeTheExecutorRunsArePublishedTogether()
    {
        Queue<Runnable> queue = new ArrayDeque<>();
        ProjectIssues queued = new ProjectIssues(queue::add);
        List<Long> versions = new ArrayList<>();
        queued.addListener((snapshot, changed) -> versions.add(snapshot.version()));

        queued.textChanged(A, MergeCase.text(OLD), null);
        queued.textChanged(A, MergeCase.text(FIXED), null);
        queued.textChanged(B, MergeCase.text(OLD), null);

        assertEquals("one run at a time", 1, queue.size());
        assertSame(ProjectIssuesSnapshot.EMPTY, queued.merged());
        queue.remove().run();
        assertEquals(1, versions.size());
        assertEquals(Set.of(A, B), queued.merged().files().keySet());
    }

    @Test
    public void editDuringAMergeDoesNotMixTwoRevisions() throws InterruptedException
    {
        Queue<Runnable> queue = new ArrayDeque<>();
        ProjectIssues queued = new ProjectIssues(queue::add);
        queued.bind(new IssueMapping("demo", ""));
        SourceText text = MergeCase.text(OLD);
        queued.textChanged(A, text, null);
        queued.acceptRefresh(queued.startRefresh(Layer.BASELINE), complete(issue("k1", A, 2)));
        queue.remove().run();
        List<String> published = new ArrayList<>();
        queued.addListener((snapshot, changed) -> published.add(
            snapshot.baseline().analysisId() + ' ' + MergeCase.describe(snapshot.files().get(A))));

        queued.acceptRefresh(queued.startRefresh(Layer.BASELINE), result("main", "r2", Completeness.COMPLETE,
            issue("k2", A, 2).withLocation(null, "hash of another line")));
        Thread run = new Thread(queue.remove());
        run.setDaemon(true);
        // Looking for a line hash needs the monitor of the text, so the merge stops here.
        synchronized (text)
        {
            run.start();
            awaitBlocked(run);
            queued.textChanged(A, MergeCase.text(SHIFTED), null);
        }
        run.join(10_000);

        assertEquals(List.of("r2 k2@2*", "r2 k2@2*"), published);
    }

    private static void awaitBlocked(Thread thread) throws InterruptedException
    {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (thread.getState() != Thread.State.BLOCKED)
        {
            assertTrue("the merge did not stop", thread.isAlive() && System.nanoTime() < deadline);
            Thread.sleep(1);
        }
    }

    @Test
    public void listenersAreCalledOutsideLocks()
    {
        List<Boolean> finished = new ArrayList<>();
        issues.addListener((snapshot, changed) ->
        {
            CountDownLatch done = new CountDownLatch(1);
            Thread other = new Thread(() ->
            {
                issues.ticketOf(A);
                issues.startRefresh(Layer.BASELINE);
                done.countDown();
            });
            other.setDaemon(true);
            other.start();
            finished.add(await(done));
        });

        issues.textChanged(A, MergeCase.text(OLD), null);

        assertEquals(List.of(true), finished);
    }

    private static boolean await(CountDownLatch latch)
    {
        try
        {
            return latch.await(10, TimeUnit.SECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Test
    public void changeMadeByAListenerIsPublishedAfterTheCurrentSnapshot()
    {
        List<Long> versions = new ArrayList<>();
        issues.addListener((snapshot, changed) ->
        {
            if (!snapshot.files().containsKey(B))
            {
                issues.textChanged(B, MergeCase.text(OLD), null);
            }
        });
        issues.addListener((snapshot, changed) -> versions.add(snapshot.version()));
        long before = issues.merged().version();

        issues.textChanged(A, MergeCase.text(OLD), null);

        assertEquals(List.of(before + 1, before + 2), versions);
    }

    @Test
    public void failingListenerDoesNotStopTheOthers()
    {
        List<Long> versions = new ArrayList<>();
        issues.addListener((snapshot, changed) ->
        {
            throw new IllegalStateException("listener");
        });
        issues.addListener((snapshot, changed) -> versions.add(snapshot.version()));

        for (SourceText text : List.of(MergeCase.text(OLD), MergeCase.text(FIXED)))
        {
            try
            {
                issues.textChanged(A, text, null);
                fail("the failure must reach the executor");
            }
            catch (IllegalStateException e)
            {
                assertEquals("listener", e.getMessage());
            }
        }
        assertEquals(2, versions.size());
    }

    @Test
    public void bindingDropsEverything()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));
        List<Set<String>> changes = new ArrayList<>();
        issues.addListener((snapshot, changed) -> changes.add(changed));

        issues.bind(null);

        assertEquals(List.of(Set.of(A)), changes);
        assertTrue(issues.merged().files().isEmpty());
        assertFalse(issues.merged().baseline().isLoaded());
    }

    // Projections

    @Test
    public void projectionsOfOneSnapshot()
    {
        issues.bind(new IssueMapping("demo", "conf"));
        load(Layer.BASELINE, complete(issue("k1", "conf/" + A, 2, SonarSeverity.BLOCKER),
            issue("k2", "conf/" + B, 0, SonarSeverity.INFO), issue("p1", "", 0, SonarSeverity.CRITICAL),
            issue("o1", "other/C.bsl", 4, SonarSeverity.MINOR)));
        ProjectIssuesSnapshot snapshot = issues.merged();

        IssueProjection whole = snapshot.whole(ChangeScope.unknown());
        assertEquals(new SeverityCounts(1, 1, 0, 1, 1), whole.counts());
        assertEquals("p1@project o1@outside", MergeCase.describe(whole.withoutFile()));
        assertEquals(List.of(A, B), whole.files().stream().map(FileIssues::path).toList());

        assertEquals(new SeverityCounts(1, 0, 0, 0, 0), snapshot.file(A, ChangeScope.unknown()).counts());
        assertEquals(0, snapshot.file("src/None.bsl", ChangeScope.unknown()).counts().total());
        assertEquals("k2@file", MergeCase.describe(
            snapshot.changes(ChangeScope.of(Set.of(B, "src/None.bsl"))).files().get(0)));
    }

    @Test
    public void onlyIssuesHiddenInMyFilesAreFixedByMe()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2), issue("k2", B, 2)));
        for (String path : List.of(A, B))
        {
            change(path, FIXED, MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)), MergeCase.analysis(FIXED));
        }
        ProjectIssuesSnapshot snapshot = issues.merged();
        ChangeScope mine = ChangeScope.of(Set.of(A));

        assertEquals("hidden, but not counted", " | hidden k2", shown(B));
        assertEquals(OptionalInt.of(1), snapshot.whole(mine).fixedLocally());
        assertEquals(OptionalInt.of(1), snapshot.changes(mine).fixedLocally());
        assertEquals(OptionalInt.of(1), snapshot.file(A, mine).fixedLocally());
        assertEquals(OptionalInt.of(0), snapshot.file(B, mine).fixedLocally());
        assertEquals(OptionalInt.empty(), snapshot.whole(ChangeScope.unknown()).fixedLocally());
        assertEquals(OptionalInt.empty(), snapshot.file(A, ChangeScope.unknown()).fixedLocally());
        assertEquals(OptionalInt.empty(), snapshot.changes(ChangeScope.unknown()).fixedLocally());
    }

    @Test
    public void unknownChangesAreNotNoChanges()
    {
        load(Layer.BASELINE, complete(issue("k1", A, 2)));

        assertFalse(issues.merged().changes(ChangeScope.unknown()).known());
        assertTrue(issues.merged().changes(ChangeScope.of(Set.of())).known());
        assertEquals(0, issues.merged().changes(ChangeScope.of(Set.of())).counts().total());
    }

    @Test
    public void projectWithoutAServerShowsLiveIssues()
    {
        ProjectIssues unbound = new ProjectIssues(Runnable::run);
        FileTicket ticket = unbound.textChanged(A, MergeCase.text(OLD), null);
        unbound.acceptLive(ticket, MergeCase.analysis(OLD, MergeCase.live(MAGIC, 2)));

        assertEquals("?MagicNumber@2", MergeCase.describe(unbound.merged().files().get(A)));
    }
}
