/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.EDT;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.MAGIC;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.MODULE;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.PATH;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.SIZE;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.UNUSED;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.analysed;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.analysis;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.delete;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.describe;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.hashed;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.insert;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.layer;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.live;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.replace;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.server;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.text;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.textOnly;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.withMessage;
import static ru.jimmo.edt.sonarq.core.merge.MergeCase.withRange;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;
import ru.jimmo.edt.sonarq.core.suppress.LineAnchor;

/** Tests for {@link FileMerger}, one per scenario; see {@link MergeCase} for the notation. */
public class FileMergerTest
{
    private static final AnalysedFile UNAVAILABLE = AnalysedFile.unavailable(PATH, "r1");

    /** Generous for a loaded CI machine; the merge itself takes a fraction of a second. */
    private static final long LARGE_MODULE_LIMIT_MILLIS = 5_000;

    // Difference between the live results

    @Test
    public void issueMovesDownAfterLinesAreInsertedAbove()
    {
        FileIssues merged = new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .current(insert(MODULE, 1, "// Скидки", ""), live(MAGIC, 4)).merge();

        assertEquals("k1@4", describe(merged));
        assertEquals(2, merged.issues().get(0).analysedLine());
        assertEquals(LiveState.COMPLETE, merged.liveState());
        assertEquals(LiveMode.COMPARED, merged.liveMode());
        assertFalse(merged.stale());
    }

    @Test
    public void issueFixedOnItsLine()
    {
        assertEquals("k2@8 | hidden k1", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2), live(MAGIC, 8)), server("k1", MAGIC, 2),
                server("k2", MAGIC, 8)))
            .current(replace(MODULE, 2, "    Ставка = СтавкаПоУмолчанию();"), live(MAGIC, 8)).merge()));
    }

    @Test
    public void lastUseOfVariableRemovedAddsIssueOnUnchangedLine()
    {
        assertEquals("+UnusedLocalVariable@2", describe(new MergeCase().baseline(layer(analysed(MODULE)))
            .current(replace(MODULE, 3, "    Итог = Заказ.Сумма;"), live(UNUSED, 2)).merge()));
    }

    @Test
    public void shortenedMethodLosesIssueOnUnchangedHeader()
    {
        assertEquals(" | hidden k1", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(SIZE, 1)), server("k1", SIZE, 1)))
            .current(delete(MODULE, 3, 3)).live(LiveState.COMPLETE, analysis(delete(MODULE, 3, 3))).merge()));
    }

    @Test
    public void methodSizeIssueStaysWhenOnlyItsMessageChanges()
    {
        assertEquals("k1@1", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, withMessage(live(SIZE, 1), "5 lines")), server("k1", SIZE, 1)))
            .current(delete(MODULE, 3, 3), withMessage(live(SIZE, 1), "4 lines")).merge()));
    }

    @Test
    public void suppressionCommentsAroundUnchangedLineHideTheIssue()
    {
        List<String> suppressed = insert(insert(MODULE, 3, "    // BSLLS:MagicNumber-on"), 2,
            "    // BSLLS:MagicNumber-off");

        assertEquals("k2@10 | hidden k1", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2), live(MAGIC, 8)), server("k1", MAGIC, 2),
                server("k2", MAGIC, 8)))
            .current(suppressed, live(MAGIC, 10)).merge()));
    }

    @Test
    public void suppressionMovedBetweenIdenticalLinesIsOneFixAndOneNewIssue()
    {
        List<String> twins = replace(MODULE, 8, "    Ставка = 5;");
        List<String> secondSuppressed = insert(twins, 8, "    // BSLLS-off");
        List<String> firstSuppressed = insert(twins, 2, "    // BSLLS:MagicNumber-off");
        AnalysedFile analysed = analysed(secondSuppressed, live(MAGIC, 2));
        MergeCase merge = new MergeCase().current(firstSuppressed, live(MAGIC, 9));

        assertEquals("+MagicNumber@9 | hidden k1",
            describe(merge.baseline(layer(analysed, server("k1", MAGIC, 2))).merge()));
        assertEquals("the old issue is resolved on the server", "+MagicNumber@9",
            describe(merge.baseline(layer(analysed)).merge()));
    }

    @Test
    public void editedLineKeepsItsIssueWhenTheEngineStillReportsIt()
    {
        assertEquals("k1@2", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .current(replace(MODULE, 2, "    СтавкаСкидки = 5;"), live(MAGIC, 2)).merge()));
    }

    @Test
    public void otherMessageOnRewrittenLineIsAnotherIssue()
    {
        assertEquals("+MagicNumber@2 | hidden k1", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, withMessage(live(MAGIC, 2), "5")), server("k1", MAGIC, 2)))
            .current(replace(MODULE, 2, "    Ставка = 9;"), withMessage(live(MAGIC, 2), "9")).merge()));
    }

    @Test
    public void oneOfTwoIssuesOnTheSameLineIsFixed()
    {
        List<String> before = replace(MODULE, 2, "    Ставка = 5 * 7;");
        SonarIssue five = withRange(withMessage(server("k5", MAGIC, 2), "5"), 13, 14);
        SonarIssue seven = withRange(withMessage(server("k7", MAGIC, 2), "7"), 17, 18);

        assertEquals("k7@2 | hidden k5", describe(new MergeCase()
            .baseline(layer(analysed(before, five, seven), five, seven))
            .current(replace(MODULE, 2, "    Ставка = Минимум * 7;"), withMessage(live(MAGIC, 2), "7")).merge()));
    }

    @Test
    public void serverIssueNeverReportedLiveOnlyMoves()
    {
        assertEquals("k1@5", describe(new MergeCase()
            .baseline(layer(analysed(MODULE), server("k1", MAGIC, 4)))
            .current(insert(MODULE, 1, "// Скидки")).live(LiveState.COMPLETE,
                analysis(insert(MODULE, 1, "// Скидки"))).merge()));
    }

    @Test
    public void liveIssueOfTheOldTextUnknownToTheServerIsNotNew()
    {
        assertEquals("", describe(new MergeCase().baseline(layer(analysed(MODULE, live(MAGIC, 2))))
            .current(insert(MODULE, 1, "// Скидки"), live(MAGIC, 3)).merge()));
    }

    @Test
    public void liveIssueUnknownToTheServerIsShownAsNewOnceItsLineIsRewritten()
    {
        assertEquals("+MagicNumber@2", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2))))
            .current(replace(MODULE, 2, "    СтавкаСкидки = 5;"), live(MAGIC, 2)).merge()));
    }

    @Test
    public void ruleNotEvaluatedLiveIsOnlyMoved()
    {
        List<String> current = replace(insert(MODULE, 1, "// Скидки"), 5, "    Заказ.Скидка = Макс(Итог, 0);");

        assertEquals("e1@4 e2@?", describe(new MergeCase()
            .baseline(layer(analysed(MODULE), server("e1", EDT, 3), server("e2", EDT, 4)))
            .current(current).live(LiveState.COMPLETE, analysis(current)).merge()));
    }

    @Test
    public void ruleEvaluatedOnlyOnOneTextRemovesNothing()
    {
        LiveAnalysis withoutMagic = new LiveAnalysis(MergeCase.ENGINE, text(MODULE), Set.of(SIZE), List.of());

        assertEquals("k1@2", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .live(LiveState.COMPLETE, withoutMagic).merge()));
    }

    @Test
    public void newFileHasOnlyNewIssues()
    {
        assertEquals("+MagicNumber@2 +MagicNumber@8", describe(new MergeCase()
            .baseline(layer(AnalysedFile.absent(PATH, "r1")))
            .current(MODULE, live(MAGIC, 2), live(MAGIC, 8)).merge()));
    }

    // States of the live analysis

    @Test
    public void engineStillStartingMovesIssuesAndRemovesNothing()
    {
        FileIssues merged = new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.PENDING), server("k1", MAGIC, 2)))
            .current(insert(MODULE, 1, "// Скидки")).live(LiveState.PENDING, null).merge();

        assertEquals("k1@3", describe(merged));
        assertEquals(LiveState.PENDING, merged.liveState());
        assertEquals(LiveMode.NONE, merged.liveMode());
    }

    @Test
    public void failedEngineRemovesNothing()
    {
        FileIssues merged = new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .current(insert(MODULE, 1, "// Скидки")).live(LiveState.FAILED, null).merge();

        assertEquals("k1@3", describe(merged));
        assertEquals(LiveState.FAILED, merged.liveState());
    }

    @Test
    public void parseErrorInCurrentTextKeepsPreviousResultAsStale()
    {
        List<String> parsed = replace(MODULE, 2, "    Ставка = СтавкаПоУмолчанию();");
        FileIssues merged = new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .current(insert(parsed, 1, "Если Тогда ("))
            .live(LiveState.FAILED, analysis(parsed, live(UNUSED, 8))).merge();

        assertEquals("+UnusedLocalVariable@9~ | hidden k1", describe(merged));
        assertEquals(LiveState.FAILED, merged.liveState());
        assertTrue(merged.stale());
    }

    @Test
    public void aSyntaxErrorDoesNotMakeTheIssuesOfTheServerOutdated()
    {
        List<String> parsed = insert(MODULE, 1, "// Скидки");
        FileIssues merged = new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .current(insert(parsed, 1, "Если Тогда ("))
            .live(LiveState.FAILED, analysis(parsed, live(MAGIC, 3), live(UNUSED, 9))).merge();

        assertEquals("only the live one is of an earlier text", "k1@4 +UnusedLocalVariable@10~", describe(merged));
        assertEquals(LiveState.FAILED, merged.liveState());
    }

    @Test
    public void aDirectPlaceWinsOverThatOfAnOutdatedResult()
    {
        List<String> renamed = replace(MODULE, 2, "    Тариф = 5;");
        List<String> restored = insert(insert(renamed, 2, "    Ставка = 5;"), 12, "Если Тогда (");
        assertEquals("k1@2", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .current(restored).live(LiveState.FAILED, analysis(renamed, live(MAGIC, 2))).merge()));
    }

    @Test
    public void aPlaceKnownOnlyFromAnOutdatedResultIsMarked()
    {
        List<String> renamed = replace(MODULE, 2, "    Тариф = 5;");
        assertEquals("k1@3~", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .current(insert(renamed, 1, "// Скидки"))
            .live(LiveState.FAILED, analysis(renamed, live(MAGIC, 2))).merge()));
    }

    @Test
    public void lineRestoredAfterAnOutdatedResultShowsItsIssueAgain()
    {
        assertEquals("k1@3", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .current(insert(MODULE, 1, "// Скидки"))
            .live(LiveState.PENDING, analysis(replace(MODULE, 2, "    Ставка = Константа();"))).merge()));
    }

    @Test
    public void returnToTheAnalysedTextVoidsAnOutdatedResult()
    {
        assertEquals("k1@2", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .live(LiveState.PENDING, analysis(delete(MODULE, 3, 3), live(UNUSED, 2))).merge()));
    }

    @Test
    public void completeResultOfAnOlderTextIsStale()
    {
        FileIssues merged = new MergeCase().baseline(layer(analysed(MODULE)))
            .current(insert(MODULE, 1, "// Скидки"))
            .live(LiveState.COMPLETE, analysis(replace(MODULE, 3, "    Итог = 0;"), live(UNUSED, 2))).merge();

        assertEquals("+UnusedLocalVariable@3~", describe(merged));
        assertEquals(LiveState.STALE, merged.liveState());
    }

    @Test
    public void analysedTextStillAnalysedAddsAndRemovesNothing()
    {
        List<String> current = replace(MODULE, 9, "    Сообщить(100);");
        FileIssues merged = new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.PENDING), server("k1", MAGIC, 2)))
            .current(current, live(MAGIC, 9)).merge();

        assertEquals("k1@2", describe(merged));
        assertEquals(LiveState.PENDING, merged.liveState());
    }

    @Test
    public void failedAnalysisOfTheOldTextShowsLiveIssuesOnChangedLinesOnly()
    {
        List<String> current = replace(MODULE, 9, "    Сообщить(100);");
        FileIssues merged = new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.FAILED), server("k1", MAGIC, 2)))
            .current(current, live(MAGIC, 8), live(MAGIC, 9)).merge();

        assertEquals("k1@2 ?MagicNumber@9", describe(merged));
        assertEquals(LiveState.FAILED, merged.liveState());
        assertEquals(LiveMode.CHANGED_LINES, merged.liveMode());
    }

    @Test
    public void resultsOfDifferentEnginesAreNotCompared()
    {
        LiveAnalysis other = new LiveAnalysis("engine 2, profile 1", text(MODULE), MergeCase.LIVE_RULES, List.of());
        FileIssues merged = new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .live(LiveState.COMPLETE, other).merge();

        assertEquals("k1@2", describe(merged));
        assertEquals(LiveState.PENDING, merged.liveState());
    }

    // Relocation

    @Test
    public void identicalLinesInTwoProceduresOneDeleted()
    {
        List<String> before = insert(insert(MODULE, 9, "    Сообщить(7);"), 4, "    Сообщить(7);");
        List<String> after = delete(before, 4, 4);
        MergeCase merge = new MergeCase().baseline(layer(analysed(before, live(MAGIC, 4), live(MAGIC, 10)),
            server("k1", MAGIC, 4), server("k2", MAGIC, 10)));

        assertEquals("k2@9 | hidden k1", describe(merge.current(after, live(MAGIC, 9)).merge()));
        assertEquals("without the engine", "k2@9 | hidden k1",
            describe(merge.live(LiveState.PENDING, null).merge()));
    }

    @Test
    public void deletedHunkHidesItsIssuesWithoutTheEngine()
    {
        assertEquals("k2@2 | hidden k1", describe(new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.FAILED), server("k1", MAGIC, 2), server("k2", MAGIC, 8)))
            .current(delete(MODULE, 1, 6)).merge()));
    }

    @Test
    public void rewrittenLineWithoutTheEngineKeepsItsIssueWithoutPlace()
    {
        FileIssues merged = new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.FAILED), withRange(server("k1", MAGIC, 2), 13, 14)))
            .current(replace(MODULE, 2, "    Ставка = 9;")).merge();

        assertEquals("k1@?", describe(merged));
        SonarIssue issue = merged.issues().get(0).issue();
        assertEquals("no consumer can mark a line", 0, issue.line());
        assertNull(issue.range());
        assertEquals("no quick suppression", LineAnchor.NONE, issue.lineAnchor());
    }

    @Test
    public void movedProcedureKeepsItsIssues()
    {
        List<String> swapped = new ArrayList<>(MODULE.subList(6, 10));
        swapped.add("");
        swapped.addAll(MODULE.subList(0, 5));

        assertEquals("k2@2 k1@7", describe(new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.FAILED), server("k1", MAGIC, 2), server("k2", MAGIC, 8)))
            .current(swapped).merge()));
    }

    @Test
    public void deletedLineWithCopiesElsewhereIsNotHidden()
    {
        List<String> copied = insert(insert(delete(MODULE, 2, 2), 9, "    Ставка = 5;", "    Если Да Тогда"), 7,
            "    Ставка = 5;");

        assertEquals("k1@?", describe(new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.FAILED), server("k1", MAGIC, 2))).current(copied).merge()));
    }

    @Test
    public void exactRangeFollowsTheIndentation()
    {
        FileIssues merged = new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.FAILED), withRange(server("k1", MAGIC, 2), 13, 14)))
            .current(replace(MODULE, 2, "\t\tСтавка = 5;")).merge();

        assertEquals(new TextRange(2, 11, 2, 12), merged.issues().get(0).issue().range());
    }

    @Test
    public void changedSpacesInsideTheLineKeepTheLineButNotTheRange()
    {
        FileIssues merged = new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.FAILED), withRange(server("k1", MAGIC, 2), 13, 14)))
            .current(replace(MODULE, 2, "    Ставка=5;")).merge();

        assertEquals("k1@2", describe(merged));
        assertNull(merged.issues().get(0).issue().range());
    }

    @Test
    public void lineDelimitersByteOrderMarkAndTrailingSpacesChangeNothing()
    {
        SourceText windows = SourceText.of("\uFEFF" + String.join("  \r\n", MODULE));
        LiveAnalysis current = new LiveAnalysis(MergeCase.ENGINE, windows, MergeCase.LIVE_RULES,
            List.of(live(MAGIC, 2), live(MAGIC, 8)));

        assertEquals("k1@2", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2), live(MAGIC, 8)), server("k1", MAGIC, 2)))
            .current(windows).live(LiveState.COMPLETE, current).merge()));
    }

    // Files as a whole

    @Test
    public void fileLevelIssueStaysAFileLevelIssue()
    {
        assertEquals("k1@file", describe(new MergeCase()
            .baseline(layer(analysed(MODULE, live(SIZE, 0)), server("k1", SIZE, 0)))
            .current(insert(MODULE, 1, "// Скидки"), live(SIZE, 0)).merge()));
    }

    @Test
    public void fileLevelIssueIsRemovedOnlyWhenTheEngineConfirms()
    {
        MergeCase merge = new MergeCase()
            .baseline(layer(analysed(MODULE, live(SIZE, 0)), server("k1", SIZE, 0)));

        assertEquals("k1@file", describe(merge.live(LiveState.FAILED, null).merge()));
        assertEquals(" | hidden k1", describe(merge.live(LiveState.COMPLETE, analysis(MODULE)).merge()));
    }

    @Test
    public void deletedFileCountsAllItsIssuesOnce()
    {
        FileIssues merged = new MergeCase()
            .baseline(layer(UNAVAILABLE, hashed("k1", MAGIC, 2, MODULE), server("k0", SIZE, 0)))
            .mergeRequest(layer(UNAVAILABLE, hashed("m1", MAGIC, 2, MODULE))).mergeDeleted();

        assertEquals(" | hidden k0 k1", describe(merged));
        assertEquals(SeverityCounts.ZERO, merged.counts());
    }

    @Test
    public void unreadFileKeepsTheReportedLines()
    {
        FileIssues merged = FileMerger.merge(new FileMergeInput(PATH, null, false, LiveState.NOT_ANALYSED, null,
            null, layer(UNAVAILABLE, server("k1", MAGIC, 2), server("k0", SIZE, 0)), null));

        assertEquals("k0@file k1@2*", describe(merged));
    }

    @Test
    public void projectLevelIssueHasNoFile()
    {
        List<MergedIssue> merged = FileMerger.mergeWithoutFile(ListedIssues.of(List.of(server("k1", EDT, 0))),
            ListedIssues.of(List.of(server("m1", MAGIC, 3))),
            issue -> issue.line() == 0 ? IssuePlace.PROJECT : IssuePlace.OUTSIDE);

        assertEquals("k1@project m1@outside#m1", describe(merged));
        assertNull(merged.get(0).path());
    }

    // Without the analysed text

    @Test
    public void analysedTextNotAvailableShowsLiveIssuesOnChangedLinesAndRemovesNothing()
    {
        FileIssues merged = new MergeCase()
            .baseline(layer(UNAVAILABLE, hashed("k1", MAGIC, 2, MODULE), hashed("k2", SIZE, 7, MODULE)))
            .current(replace(MODULE, 9, "    Сообщить(100);"), live(MAGIC, 2), live(MAGIC, 8), live(MAGIC, 9))
            .changedLines(9).merge();

        assertEquals("k1@2 k2@7 ?MagicNumber@9", describe(merged));
        assertEquals(LiveMode.CHANGED_LINES, merged.liveMode());
    }

    @Test
    public void unknownChangedLinesShowNoLiveIssuesAndSaySo()
    {
        FileIssues merged = new MergeCase().baseline(layer(UNAVAILABLE))
            .current(MODULE, live(MAGIC, 2)).merge();

        assertEquals("", describe(merged));
        assertEquals(LiveMode.NOT_COMPARABLE, merged.liveMode());
    }

    @Test
    public void lineHashAloneIsNotEnoughForAMovedLine()
    {
        MergeCase merge = new MergeCase().current(insert(MODULE, 1, "// Скидки"));

        assertEquals("no context", "k1@?",
            describe(merge.baseline(layer(UNAVAILABLE, hashed("k1", MAGIC, 2, MODULE))).merge()));
        assertEquals("confirmed by the neighbours", "k1@3", describe(merge.baseline(layer(UNAVAILABLE,
            hashed("k1", MAGIC, 2, MODULE).withAnchor(text(MODULE).anchorAt(2)))).merge()));
    }

    @Test
    public void ambiguousOrMissingEvidenceLeavesThePlaceUnknown()
    {
        List<String> twice = insert(MODULE, 9, "    Ставка = 5;");

        assertEquals("the hash matches two lines", "k1@?", describe(new MergeCase()
            .baseline(layer(UNAVAILABLE, hashed("k1", MAGIC, 2, twice))).current(twice).merge()));
        assertEquals("no hash and no anchor", "k1@?", describe(new MergeCase()
            .baseline(layer(UNAVAILABLE, server("k1", MAGIC, 2))).merge()));
        assertEquals("the hash is of another line", "k1@?", describe(new MergeCase()
            .baseline(layer(UNAVAILABLE, hashed("k1", MAGIC, 2, List.of("", "Другое();")))).merge()));
    }

    @Test
    public void liveDiagnosticOnTheSameCodeDoesNotProveThePlace()
    {
        List<String> current = insert(MODULE, 1, "// Скидки");

        assertEquals("k1@?", describe(new MergeCase()
            .baseline(layer(UNAVAILABLE, hashed("k1", MAGIC, 2, MODULE)))
            .current(current, live(MAGIC, 3)).changedLines(1).merge()));
    }

    @Test
    public void liveDiagnosticOnACopyOfTheLineIsNotTheServerIssue()
    {
        List<String> twins = replace(MODULE, 9, "    Ставка = 5;");

        assertEquals("?MagicNumber@9 k1@?", describe(new MergeCase()
            .baseline(layer(UNAVAILABLE, hashed("k1", MAGIC, 2, twins).withAnchor(text(twins).anchorAt(2))))
            .current(twins, live(MAGIC, 9)).changedLines(9).merge()));
        assertEquals("the reported line was rewritten, its copy is the only one now", "?MagicNumber@9 k1@?",
            describe(new MergeCase().baseline(layer(UNAVAILABLE, hashed("k1", MAGIC, 2, twins)))
                .current(replace(twins, 2, "    Ставка = Предел();"), live(MAGIC, 9)).changedLines(9).merge()));
    }

    @Test
    public void rewritingAnUnchangedLineDoesNotShowItsFilteredDiagnostic()
    {
        assertEquals("?MagicNumber@9~", describe(new MergeCase().baseline(layer(UNAVAILABLE))
            .current(replace(MODULE, 2, "    Ставка = (;"))
            .live(LiveState.FAILED, analysis(MODULE, live(MAGIC, 2), live(MAGIC, 9))).changedLines(9).merge()));
    }

    @Test
    public void analysedTextOfAnotherRevisionIsNotTrusted()
    {
        List<String> other = insert(MODULE, 1, "// Другая версия");

        assertEquals("k1@2", describe(new MergeCase()
            .baseline(layer(textOnly(other, LiveState.FAILED), hashed("k1", MAGIC, 2, MODULE))).merge()));
    }

    @Test
    public void analysedTextStillReadKeepsTheReportedLines()
    {
        assertEquals("k1@2*", describe(new MergeCase()
            .baseline(layer(AnalysedFile.pending(PATH, "r1"), server("k1", MAGIC, 2)))
            .live(LiveState.PENDING, null).merge()));
    }

    // Merge request

    @Test
    public void mergeRequestWithFewerIssuesRemovesNothing()
    {
        assertEquals("k1@3 k2@9#m2", describe(new MergeCase()
            .baseline(layer(textOnly(MODULE, LiveState.FAILED), server("k1", MAGIC, 2), server("k2", MAGIC, 8)))
            .mergeRequest(layer(textOnly(MODULE, LiveState.FAILED), server("m2", MAGIC, 8)))
            .current(insert(MODULE, 1, "// Скидки")).merge()));
    }

    @Test
    public void fixedIssuesOnIdenticalLinesOfTwoLayersAreCountedSeparately()
    {
        List<String> twins = replace(MODULE, 8, "    Ставка = 5;");
        AnalysedFile analysed = analysed(twins, live(MAGIC, 2), live(MAGIC, 8));
        List<String> current = replace(replace(twins, 2, "    Ставка = Первая();"), 8, "    Ставка = Вторая();");

        assertEquals(" | hidden k1 m1", describe(new MergeCase()
            .baseline(layer(analysed, server("k1", MAGIC, 2)))
            .mergeRequest(layer(analysed, server("m1", MAGIC, 8)))
            .current(current).live(LiveState.COMPLETE, analysis(current)).merge()));
    }

    @Test
    public void fixedIssueOfBothLayersIsCountedOnce()
    {
        List<String> shifted = insert(MODULE, 1, "// Скидки");
        List<String> rewritten = replace(MODULE, 2, "    Ставка = 7;");
        List<String> fixed = replace(MODULE, 2, "    Ставка = Константа();");
        MergeCase merge = new MergeCase()
            .baseline(layer(analysed(MODULE, live(MAGIC, 2)), server("k1", MAGIC, 2)))
            .current(fixed).live(LiveState.COMPLETE, analysis(fixed));

        assertEquals("the line moved", " | hidden k1", describe(merge
            .mergeRequest(layer(analysed(shifted, live(MAGIC, 3)), server("m1", MAGIC, 3))).merge()));
        assertEquals("the line changed, the key did not", " | hidden k1", describe(merge
            .mergeRequest(layer(analysed(rewritten, live(MAGIC, 2)), server("k1", MAGIC, 2))).merge()));
    }

    @Test
    public void issuesOutsideTheProjectAreJoinedByTheirFile()
    {
        List<MergedIssue> merged = FileMerger.mergeWithoutFile(
            ListedIssues.of(List.of(outside("a", "other/A.bsl"), outside("b", "other/B.bsl"))),
            ListedIssues.of(List.of(outside("mb", "other/B.bsl"), outside("ma", "other/A.bsl"))),
            issue -> IssuePlace.OUTSIDE);

        assertEquals("a@outside#ma b@outside#mb", describe(merged));
    }

    private static SonarIssue outside(String key, String path)
    {
        return new SonarIssue(key, MAGIC, SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL, "demo:" + path, "Fix", 3);
    }

    @Test
    public void mergeRequestIssueEqualToLiveIssueIsShownOnce()
    {
        List<String> branch = replace(MODULE, 9, "    Возврат;");
        MergeCase merge = new MergeCase().baseline(layer(analysed(MODULE)))
            .current(insert(branch, 1, "// Скидки"), live(UNUSED, 9));

        assertEquals("k1 was reported on the same revision", "m1@9#m1", describe(merge
            .mergeRequest(layer(analysed(branch, live(UNUSED, 8)), server("m1", UNUSED, 8))).merge()));
        assertEquals("only the place matches", "m1@9#m1", describe(merge
            .mergeRequest(layer(textOnly(branch, LiveState.FAILED), server("m1", UNUSED, 8))).merge()));
    }

    @Test
    public void issueResolvedInTheMergeRequestIsNotNew()
    {
        List<String> branch = replace(MODULE, 9, "    Возврат;");
        AnalysedFile analysed = analysed(branch, live(UNUSED, 8));
        MergeCase merge = new MergeCase().baseline(layer(analysed(MODULE))).current(branch, live(UNUSED, 8));

        assertEquals("", describe(merge.mergeRequest(layer(analysed)).merge()));
        assertEquals("an incomplete list proves nothing", "?UnusedLocalVariable@8",
            describe(merge.mergeRequest(new ServerLayer(ListedIssues.EMPTY, false, analysed)).merge()));
    }

    // Incomplete server data

    @Test
    public void truncatedBaselineShowsOldLiveIssuesAsUnverified()
    {
        List<String> current = replace(MODULE, 9, "    Сообщить(100);");
        ServerLayer truncated = new ServerLayer(ListedIssues.of(List.of(server("k1", MAGIC, 2))), false,
            analysed(MODULE, live(MAGIC, 2), live(MAGIC, 8)));

        assertEquals("k1@2 ?MagicNumber@8 +MagicNumber@9", describe(new MergeCase().baseline(truncated)
            .current(current, live(MAGIC, 2), live(MAGIC, 8), live(MAGIC, 9)).merge()));
    }

    @Test
    public void unconfirmedIssueIsPlacedOnlyInTheTextItWasReportedOn()
    {
        AnalysedFile analysed = analysed(MODULE, live(MAGIC, 2));
        List<SonarIssue> issues = List.of(server("k1", MAGIC, 2));
        MergeCase merge = new MergeCase().current(insert(MODULE, 1, "// Скидки"), live(MAGIC, 3));

        assertEquals("the same revision", "k1@3~", describe(merge
            .baseline(new ServerLayer(new ListedIssues(issues, Map.of("k1", "r1")), false, analysed)).merge()));
        assertEquals("an earlier revision", "?MagicNumber@3 k1@?~", describe(merge
            .baseline(new ServerLayer(new ListedIssues(issues, Map.of("k1", "r0")), false, analysed)).merge()));
    }

    @Test
    public void mergeRequestConfirmsAnUnconfirmedIssueOfTheBranch()
    {
        AnalysedFile analysed = textOnly(MODULE, LiveState.FAILED);
        ListedIssues unconfirmed = new ListedIssues(List.of(server("k1", MAGIC, 2)), Map.of("k1", "r1"));

        assertEquals("k1@2#m1", describe(new MergeCase().baseline(new ServerLayer(unconfirmed, false, analysed))
            .mergeRequest(layer(analysed, server("m1", MAGIC, 2))).merge()));
    }

    @Test
    public void withoutAnyServerDataEveryLiveIssueIsShown()
    {
        FileIssues merged = new MergeCase().current(MODULE, live(MAGIC, 2)).merge();

        assertEquals("?MagicNumber@2", describe(merged));
        assertEquals(LiveMode.STANDALONE, merged.liveMode());
    }

    // Identity, size

    @Test
    public void liveIssueKeepsItsIdentityWhenItMoves()
    {
        MergeCase merge = new MergeCase().baseline(layer(AnalysedFile.absent(PATH, "r1")));
        IssueId before = merge.current(MODULE, live(MAGIC, 2)).merge().issues().get(0).id();
        IssueId after = merge.current(insert(MODULE, 1, "// Скидки"), live(MAGIC, 3)).merge().issues().get(0).id();

        assertEquals(IssueOrigin.LIVE, before.origin());
        assertEquals(before, after);
    }

    @Test
    public void largeModuleIsMergedFastEnough()
    {
        List<String> before = new ArrayList<>();
        List<String> after = new ArrayList<>();
        List<SonarIssue> server = new ArrayList<>();
        List<SonarIssue> old = new ArrayList<>();
        List<SonarIssue> current = new ArrayList<>();
        for (int method = 0; before.size() < 5_000; method++)
        {
            if (method % 10 == 0)
            {
                after.add("// Метод " + method);
            }
            for (String line : List.of("Процедура Метод" + method + "()", "    Если Истина Тогда",
                "        Порог = " + method + ";", "    КонецЕсли;", "    Возврат;", "КонецПроцедуры", ""))
            {
                before.add(line);
                after.add(line);
                if (line.contains("Порог"))
                {
                    server.add(server("k" + method, MAGIC, before.size()));
                    old.add(live(MAGIC, before.size()));
                    current.add(live(MAGIC, after.size()));
                }
            }
        }
        MergeCase merge = new MergeCase()
            .baseline(new ServerLayer(ListedIssues.of(server), true, analysed(before, old.toArray(SonarIssue[]::new))))
            .current(after, current.toArray(SonarIssue[]::new));

        long start = System.nanoTime();
        FileIssues merged = merge.merge();
        long millis = (System.nanoTime() - start) / 1_000_000;

        assertEquals(server.size(), merged.issues().size());
        assertEquals(List.of(), merged.hidden());
        assertTrue(merged.issues().stream().allMatch(issue -> issue.origin() == IssueOrigin.SERVER
            && issue.place() == IssuePlace.LINE));
        assertTrue("took " + millis + " ms", millis < LARGE_MODULE_LIMIT_MILLIS);
    }
}
