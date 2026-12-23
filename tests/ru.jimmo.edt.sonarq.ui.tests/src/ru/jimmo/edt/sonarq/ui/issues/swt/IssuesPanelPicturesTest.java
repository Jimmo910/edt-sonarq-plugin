/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Tree;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.localanalysis.CheckStage;
import ru.jimmo.edt.sonarq.core.localanalysis.LocalIssueProvider;
import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.LiveMode;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.LayerStatus;
import ru.jimmo.edt.sonarq.ui.Pictures;
import ru.jimmo.edt.sonarq.ui.issues.ChangesProblem;
import ru.jimmo.edt.sonarq.ui.issues.ConnectionStatus;
import ru.jimmo.edt.sonarq.ui.issues.Grouping;
import ru.jimmo.edt.sonarq.ui.issues.IssueKey;
import ru.jimmo.edt.sonarq.ui.issues.IssuesTab;
import ru.jimmo.edt.sonarq.ui.issues.LiveStatus;
import ru.jimmo.edt.sonarq.ui.issues.RefreshProgress;
import ru.jimmo.edt.sonarq.ui.issues.RussianTexts;
import ru.jimmo.edt.sonarq.ui.issues.Samples;
import ru.jimmo.edt.sonarq.ui.issues.SeverityGroup;
import ru.jimmo.edt.sonarq.ui.issues.ViewChoices;
import ru.jimmo.edt.sonarq.ui.issues.ViewInput;
import ru.jimmo.edt.sonarq.ui.views.SessionPictures;

/**
 * Writes pictures of the view into {@code target/view-shots}, to be looked at by people. Checks only that they are
 * not empty. The theme is the one of the environment, for example
 * {@code GTK_THEME=Adwaita:dark}. Skipped without a display.
 */
public class IssuesPanelPicturesTest
{
    private static final Point WIDE = new Point(1600, 500);

    private static final Point NARROW = new Point(590, 380);

    private RussianTexts russian;

    @Before
    public void setUp()
    {
        PanelShell.assumeDisplay();
        russian = new RussianTexts();
    }

    @After
    public void tearDown()
    {
        if (russian != null)
        {
            russian.close();
        }
    }

    @Test
    public void main() throws IOException
    {
        shoot("01-main-wide", WIDE, Samples.input(), ViewChoices.DEFAULT);
        shoot("02-main-narrow", NARROW, Samples.input(), ViewChoices.DEFAULT);
        shoot("03-main-medium", new Point(1000, 400), Samples.input(), ViewChoices.DEFAULT);
        shoot("04-main-tiny", new Point(360, 420), Samples.input(), ViewChoices.DEFAULT);
        shoot("05-details-narrow", NARROW, Samples.input(), ViewChoices.DEFAULT,
            IssuesPanelPicturesTest::openDetails);
        shoot("06-details-low", new Point(650, 270), Samples.input(), ViewChoices.DEFAULT,
            IssuesPanelPicturesTest::openDetails);
        shoot("07-open-module", NARROW, Samples.input(), ViewChoices.DEFAULT.withTab(IssuesTab.OPEN_MODULE));
        ViewInput large = Samples.input().withSnapshot(Samples.large(10_000));
        shoot("08-large-counts-tiny", new Point(327, 420), large, ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT));
    }

    private static void openDetails(PanelShell window)
    {
        for (Control child : window.panel.getChildren())
        {
            if (child instanceof FilterBar bar)
            {
                bar.pressDetails();
            }
        }
    }

    @Test
    public void longTitlesOfGroups() throws IOException
    {
        String path = "src/BusinessProcesses/СогласованиеЗаказовПоставщикам/Forms/ФормаВыбораОтветственногоИсполнителя"
            + "/Module.bsl";
        ViewInput input = Samples.input().withChanges(ChangeScope.of(Set.of(path, Samples.ORDERS)))
            .withSnapshot(Samples.snapshot(Samples.loaded(6), List.of(), List.of(Samples.orders(),
                Samples.file(path, LiveState.COMPLETE, 0,
                    List.of(Samples.live(path, SonarSeverity.MAJOR, "Метод не описан", 12, "MissingDescription"))))));
        shoot("09-long-title", NARROW, input, ViewChoices.DEFAULT);
        shoot("18-long-title-selected", NARROW, input, ViewChoices.DEFAULT, window ->
        {
            Tree tree = window.panel.table().control();
            tree.setSelection(tree.getItem(0));
        });
    }

    /** The most issues a check without a server gives. */
    @Test
    public void theLargestCheck() throws IOException
    {
        int limit = LocalIssueProvider.MAX_ISSUES;
        LayerStatus check = new LayerStatus("check", "1", null, Completeness.TRUNCATED, Completeness.COMPLETE, false,
            limit, 72_203, Samples.LOADED, Map.of(SonarSeverity.MINOR, 20_000, SonarSeverity.INFO, 2_203));
        ViewInput input = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER).withSnapshot(
            Samples.snapshot(check, List.of(), List.copyOf(Samples.large(limit, 25).files().values())));
        ViewChoices whole = ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT);
        shoot("60-largest-check-wide", WIDE, input, whole);
        shoot("61-largest-check-narrow", NARROW, input, whole);
        shoot("62-largest-check-flat", WIDE, input, whole.withGrouping(Grouping.NONE),
            window ->
            {
                assertEquals(limit, window.panel.model().list().shown());
                assertEquals("a part and the row that shows more", 1001,
                    window.panel.table().control().getItemCount());
            });
        shoot("64-largest-check-show-more", WIDE, input, whole.withGrouping(Grouping.NONE), window ->
        {
            // The list scrolls to its selection once after it was opened.
            window.settle();
            Tree tree = window.panel.table().control();
            tree.showItem(tree.getItem(tree.getItemCount() - 1));
        });
        shoot("63-largest-check-by-severity", WIDE, input, whole.withGrouping(Grouping.SEVERITY));
    }

    @Test
    public void lists() throws IOException
    {
        ViewChoices whole = ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT);
        shoot("10-whole-wide", WIDE, Samples.input(), whole);
        shoot("11-whole-by-rule", WIDE, Samples.input(), whole.withGrouping(Grouping.RULE));
        shoot("17-whole-by-rule-narrow", NARROW, Samples.input(), whole.withGrouping(Grouping.RULE));
        shoot("12-whole-by-severity-narrow", NARROW, Samples.input(), whole.withGrouping(Grouping.SEVERITY));
        shoot("13-whole-flat", WIDE, Samples.input(), whole.withGrouping(Grouping.NONE));
        LayerStatus truncated =
            new LayerStatus("main", "1", "abc", Completeness.TRUNCATED, Completeness.COMPLETE,
                false, 10000, 14200, Samples.LOADED);
        shoot("14-large-truncated", NARROW,
            Samples.input().withSnapshot(Samples.snapshot(truncated, List.of(),
                List.copyOf(Samples.large(10_000).files().values()))).withUnknownChanges(ChangesProblem.NO_BASE),
            whole);
        shoot("15-filtered", NARROW, Samples.input(), ViewChoices.DEFAULT.withSearch("запрос")
            .toggled(SeverityGroup.OTHER));
        MergedIssue unknown = Samples.goods().issues().get(4);
        shoot("16-unknown-line", new Point(1200, 420), Samples.input(), whole,
            window -> window.panel.reveal(IssueKey.of(unknown)));
    }

    @Test
    public void pages() throws IOException
    {
        ViewInput empty = Samples.input().withSnapshot(null);
        page("20-not-connected", empty.withConnection(ConnectionStatus.NOT_CONFIGURED));
        page("21-loading", empty.withProgress(new RefreshProgress(2100, 4560)));
        page("22-never-loaded", empty);
        page("23-proposed",
            empty.withConnection(ConnectionStatus.proposed("https://sonar.example.com", "Торговля (основная)")));
        page("24-unreachable-without-list",
            empty.withConnection(ConnectionStatus.failed(ConnectionStatus.Kind.UNREACHABLE,
                "Сервер sonar.example.com не ответил за 30 секунд")));
        page("25-live-preparing",
            empty.withConnection(ConnectionStatus.WITHOUT_SERVER).withLive(LiveStatus.PREPARING));
        page("26-live-failed", empty.withConnection(ConnectionStatus.WITHOUT_SERVER)
            .withLive(LiveStatus.failed("Не хватило памяти на чтение конфигурации")));
        page("27-changes-clean", clean());
        page("35-changes-not-finished", unproven(LiveState.FAILED, LiveMode.COMPARED, true));
        page("36-changes-not-compared", unproven(LiveState.COMPLETE, LiveMode.NOT_COMPARABLE, false));
        page("28-changes-unknown", Samples.input().withUnknownChanges(ChangesProblem.NO_BASE));
        page("29-not-bound", empty.withConnection(ConnectionStatus.of(ConnectionStatus.Kind.NOT_BOUND)));
    }

    private static ViewInput clean()
    {
        return Samples.input().withChanges(ChangeScope.of(Set.of(Samples.ORDERS)))
            .withSnapshot(Samples.snapshot(Samples.loaded(5), List.of(),
                List.of(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 0, List.of()), Samples.goods())));
    }

    private static ViewInput unproven(LiveState state, LiveMode mode, boolean stale)
    {
        return clean().withSnapshot(Samples.snapshot(Samples.loaded(5), List.of(),
            List.of(Samples.file(Samples.ORDERS, state, mode, stale, 1, List.of()), Samples.goods())));
    }

    @Test
    public void banners() throws IOException
    {
        ViewInput unreachable =
            Samples.input().withConnection(ConnectionStatus.failed(ConnectionStatus.Kind.UNREACHABLE, null));
        shoot("30-unreachable-wide", WIDE, unreachable, ViewChoices.DEFAULT);
        shoot("31-unreachable-narrow", NARROW, unreachable, ViewChoices.DEFAULT);
        FileIssues live = Samples.file(Samples.ORDERS, LiveState.COMPLETE, LiveMode.STANDALONE, false, 0,
            Samples.orders().issues().subList(0, 2));
        shoot("37-unreachable-live-only", NARROW,
            unreachable.withSnapshot(Samples.snapshot(LayerStatus.NOT_LOADED, List.of(), List.of(live))),
            ViewChoices.DEFAULT);
        FileIssues lines =
            Samples.file(Samples.ORDER, LiveState.COMPLETE, LiveMode.CHANGED_LINES, false, 0,
                Samples.order().issues());
        ViewInput limited = Samples.input().withSnapshot(
            Samples.snapshot(Samples.loaded(13), List.of(), List.of(Samples.orders(), lines, Samples.goods())));
        shoot("38-not-compared-wide", WIDE, limited, ViewChoices.DEFAULT);
        shoot("39-not-compared-narrow", NARROW, limited, ViewChoices.DEFAULT);
        shoot("32-live-failed", NARROW,
            Samples.input().withLive(LiveStatus.failed("Не хватило памяти на чтение конфигурации")),
            ViewChoices.DEFAULT);
        shoot("33-live-preparing", WIDE, Samples.input().withLive(LiveStatus.PREPARING), ViewChoices.DEFAULT);
        ViewInput checking = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER)
            .withProgress(new RefreshProgress(665, 2184, false, null, null, CheckStage.analyzing(5)));
        shoot("43-checking-narrow", NARROW, checking, ViewChoices.DEFAULT);
        shoot("44-checking-wide", WIDE, checking, ViewChoices.DEFAULT);
        page("45-checking-without-list", checking.withSnapshot(null));
        shoot("34-refreshing", NARROW, Samples.input().withProgress(new RefreshProgress(2100, 4560)),
            ViewChoices.DEFAULT);
    }

    /** What the user sees for states of a real session, in the words of the mapper. */
    @Test
    public void sessions() throws IOException
    {
        for (Map.Entry<String, ViewInput> state : SessionPictures.inputs().entrySet())
        {
            shoot(state.getKey(), NARROW, state.getValue(), ViewChoices.DEFAULT);
        }
        shoot("56-session-wide", WIDE, SessionPictures.inputs().get("50-session-good"), ViewChoices.DEFAULT);
        shoot("57-session-checked-wide", WIDE, SessionPictures.inputs().get("52-session-checked"),
            ViewChoices.DEFAULT);
        shoot("58-session-not-analysed-wide", WIDE, SessionPictures.inputs().get("54-session-not-analysed"),
            ViewChoices.DEFAULT);
    }

    private static void page(String name, ViewInput input) throws IOException
    {
        shoot(name, NARROW, input, ViewChoices.DEFAULT);
    }

    private static void shoot(String name, Point size, ViewInput input, ViewChoices choices) throws IOException
    {
        shoot(name, size, input, choices, _ ->
        {
        });
    }

    private static void shoot(String name, Point size, ViewInput input, ViewChoices choices,
        Consumer<PanelShell> action) throws IOException
    {
        try (PanelShell window = new PanelShell(size.x, size.y, input))
        {
            window.panel.setChoices(choices);
            window.panel.setFocus();
            action.accept(window);
            window.settle();
            Pictures.save(window.shell, name);
        }
    }
}
