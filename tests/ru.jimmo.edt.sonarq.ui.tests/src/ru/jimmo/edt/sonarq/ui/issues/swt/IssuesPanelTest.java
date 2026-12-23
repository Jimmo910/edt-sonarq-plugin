/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.DND;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeColumn;
import org.eclipse.swt.widgets.TreeItem;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.localanalysis.CheckStage;
import ru.jimmo.edt.sonarq.core.localanalysis.DiagnosticsCatalog;
import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.issues.ConnectionStatus;
import ru.jimmo.edt.sonarq.ui.issues.Grouping;
import ru.jimmo.edt.sonarq.ui.issues.IssueGroup;
import ru.jimmo.edt.sonarq.ui.issues.IssueKey;
import ru.jimmo.edt.sonarq.ui.issues.IssueList;
import ru.jimmo.edt.sonarq.ui.issues.IssuesTab;
import ru.jimmo.edt.sonarq.ui.issues.RefreshProgress;
import ru.jimmo.edt.sonarq.ui.issues.RuleTexts;
import ru.jimmo.edt.sonarq.ui.issues.RussianTexts;
import ru.jimmo.edt.sonarq.ui.issues.Samples;
import ru.jimmo.edt.sonarq.ui.issues.ScopeOption;
import ru.jimmo.edt.sonarq.ui.issues.ViewChoices;
import ru.jimmo.edt.sonarq.ui.issues.ViewInput;

/** How the widgets behave. Skipped without a display. */
public class IssuesPanelTest
{
    /** Generous for a busy build machine. */
    private static final Duration OPEN_BOUND = Duration.ofSeconds(3);

    private RussianTexts russian;

    private PanelShell window;

    @Before
    public void setUp()
    {
        PanelShell.assumeDisplay();
        russian = new RussianTexts();
    }

    @After
    public void tearDown()
    {
        if (window != null)
        {
            window.close();
        }
        if (russian != null)
        {
            russian.close();
        }
    }

    private void open(int width, int height, ViewInput input)
    {
        window = new PanelShell(width, height, input);
    }

    private Tree tree()
    {
        return window.panel.table().control();
    }

    @Test
    public void theFirstIssueIsSelectedAndEnterOpensIt()
    {
        open(1200, 400, Samples.input());
        assertEquals(47, window.panel.getSelectedIssue().issue().line());
        send(tree(), SWT.DefaultSelection, tree().getSelection()[0]);
        assertEquals(List.of("open 47"), window.actions);
    }

    @Test
    public void enterFoldsAGroup()
    {
        open(1200, 400, Samples.input());
        TreeItem group = tree().getItem(0);
        assertTrue(group.getExpanded());
        send(tree(), SWT.DefaultSelection, group);
        assertFalse(group.getExpanded());
        assertEquals(1, window.panel.getChoices().expansion().size());
    }

    @Test
    public void buttonsAskTheHost()
    {
        open(1200, 400, Samples.input());
        for (String label : List.of("Обновить", "Настройки", "Перейти к строке", "Подавить", "Описание правила"))
        {
            button(label).press();
        }
        assertEquals(List.of("refresh", "settings", "open 47", "suppress 47",
            "rule bsl-language-server:CreateQueryInCycle"), window.actions);
        window.actions.clear();
        window.panel.setInput(Samples.input()
            .withConnection(ConnectionStatus.failed(ConnectionStatus.Kind.UNREACHABLE, null)));
        button("Повторить").press();
        button("Подробнее").press();
        assertEquals(List.of("retry SERVER", "details SERVER"), window.actions);
    }

    @Test
    public void everyButtonHasAName()
    {
        open(590, 380, Samples.input());
        for (FlatButton button : buttons(window.panel))
        {
            assertFalse(button.accessibleName().isBlank());
        }
    }

    @Test
    public void theSelectedIssueIsCopied()
    {
        open(1200, 400, Samples.input());
        Event event = new Event();
        event.stateMask = SWT.MOD1;
        event.keyCode = 'c';
        tree().notifyListeners(SWT.KeyDown, event);
        Clipboard clipboard = new Clipboard(window.display);
        String text = (String)clipboard.getContents(TextTransfer.getInstance());
        clipboard.dispose();
        assertTrue(text, text.startsWith("Критичное: Запрос выполняется в цикле"));
    }

    @Test
    public void theSearchFiltersAfterAPauseAndCanBeCleared()
    {
        open(1200, 400, Samples.input());
        Text search = find(window.panel, Text.class).getFirst();
        search.setText("транзакция");
        window.run(Duration.ofSeconds(5), () -> window.panel.model().list().shown() == 1);
        assertEquals(64, window.panel.getSelectedIssue().issue().line());
        search.setText("нет такого");
        window.run(Duration.ofSeconds(5), () -> window.panel.model().page() != null);
        assertNull(window.panel.getSelectedIssue());
        button("Сбросить фильтр").press();
        assertEquals("", search.getText());
        assertEquals(6, window.panel.model().list().shown());
    }

    @Test
    public void aNarrowPanelShowsTheDetailsInsteadOfTheList()
    {
        open(590, 380, Samples.input());
        assertTrue(tree().isVisible());
        FlatButton open = button("Перейти к строке");
        assertFalse(open.isVisible());
        button("Подробности замечания").press();
        assertTrue(open.isVisible());
        assertFalse(tree().isVisible());
        button("Назад к списку").press();
        assertTrue(tree().isVisible());
        window.shell.setSize(1200, 380);
        window.settle();
        assertTrue("both are visible in a wide panel", tree().isVisible() && open.isVisible());
    }

    @Test
    public void nothingOverlapsAtAnyWidth()
    {
        open(1600, 400, Samples.input());
        for (int width = 1600; width >= 300; width -= 70)
        {
            window.shell.setSize(width, 400);
            window.settle();
            for (Composite bar : List.of(find(window.panel, HeaderBar.class).getFirst(),
                find(window.panel, FilterBar.class).getFirst()))
            {
                checkOverlap(bar, width);
            }
        }
    }

    @Test
    public void theFilterFitsIntoATinyPanelWithLargeCounts()
    {
        open(600, 400, Samples.input().withSnapshot(Samples.large(10_000)));
        window.panel.setChoices(ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT));
        for (int width = 600; width >= 270; width -= 11)
        {
            window.shell.setSize(width, 400);
            window.settle();
            checkOverlap(find(window.panel, FilterBar.class).getFirst(), width);
        }
    }

    /** On macOS a column without a width leaves a gap in the rows and makes the list wider than its window. */
    @Test
    public void theColumnsFillTheListAndNoneIsEmpty()
    {
        open(1600, 400, Samples.input());
        for (Grouping grouping : Grouping.values())
        {
            window.panel.setChoices(ViewChoices.DEFAULT.withGrouping(grouping));
            for (int width : new int[] { 1600, 1000, 590, 327, 1300 })
            {
                window.shell.setSize(width, 400);
                window.settle();
                checkColumns(grouping + " " + width);
                assertEquals("Запрос выполняется в цикле", window.panel.getSelectedIssue().issue().message());
            }
        }
    }

    private void checkColumns(String message)
    {
        int sum = 0;
        for (TreeColumn column : tree().getColumns())
        {
            assertTrue(message, column.getWidth() > 0);
            sum += column.getWidth();
        }
        assertEquals(message, tree().getClientArea().width, sum);
    }

    /** A scroll bar comes and goes with the rows, and the size of the list stays the same. */
    @Test
    public void theColumnsFollowTheScrollBar()
    {
        open(1000, 400, Samples.input());
        window.panel.setChoices(ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT));
        window.panel.setInput(Samples.input().withSnapshot(Samples.large(400)));
        window.settle();
        checkColumns("many rows");
        window.panel.setInput(Samples.input().withSnapshot(Samples.large(20)));
        window.settle();
        checkColumns("few rows");
        for (TreeItem group : tree().getItems())
        {
            send(tree(), SWT.DefaultSelection, group);
        }
        window.settle();
        checkColumns("folded groups");
    }

    @Test
    public void aDraggedBorderChangesTheColumnsOnlyOnce()
    {
        open(1600, 400, Samples.input());
        window.panel.setChoices(ViewChoices.DEFAULT.withGrouping(Grouping.NONE));
        window.settle();
        TreeColumn[] before = tree().getColumns();
        assertEquals(5, before.length);
        int[] disposed = new int[1];
        for (TreeColumn column : before)
        {
            column.addDisposeListener(_ -> disposed[0]++);
        }
        drag(1600, 600);
        drag(600, 1600);
        window.settle();
        assertEquals("the same columns are needed again", 0, disposed[0]);
        assertArrayEquals(before, tree().getColumns());

        drag(1600, 600);
        assertEquals("not while the width changes", 0, disposed[0]);
        window.settle();
        int left = tree().getColumnCount();
        assertTrue("" + left, left < 5);
        assertEquals("once for each column that went", 5 - left, disposed[0]);
    }

    /** Changes the width in small steps without a pause between them. */
    private void drag(int from, int to)
    {
        for (int width = from; width != to; width += Integer.signum(to - from) * 20)
        {
            window.shell.setSize(width, 400);
            for (TreeColumn column : tree().getColumns())
            {
                assertTrue(width + "", column.getWidth() > 0);
            }
        }
        window.shell.setSize(to, 400);
    }

    /**
     * On macOS TreeItem.setExpanded marks a row of a virtual tree as filled. A row expanded before it got its texts
     * would stay without them.
     */
    @Test
    public void aGroupGetsItsTextsBeforeItIsExpanded()
    {
        open(1200, 400, Samples.input());
        List<String> late = new ArrayList<>();
        tree().addListener(SWT.SetData, event ->
        {
            TreeItem item = (TreeItem)event.item;
            if (item.getParentItem() == null && item.getExpanded())
            {
                late.add(item.getText());
            }
        });
        for (Grouping grouping : List.of(Grouping.RULE, Grouping.SEVERITY, Grouping.MODULE))
        {
            window.panel.setChoices(ViewChoices.DEFAULT.withGrouping(grouping));
            window.settle();
            assertEquals(grouping.toString(), List.of(), late);
            for (TreeItem group : tree().getItems())
            {
                assertTrue(group.getExpanded());
                assertFalse(group.getText().isEmpty());
            }
        }
    }

    private static void checkOverlap(Composite bar, int width)
    {
        List<Control> shown = new ArrayList<>();
        for (Control child : bar.getChildren())
        {
            if (child.getVisible() && child.getSize().x > 0)
            {
                shown.add(child);
            }
        }
        for (Control first : shown)
        {
            assertTrue(width + ": inside " + first.getBounds(),
                first.getBounds().x >= 0 && first.getBounds().x + first.getBounds().width <= width);
            for (Control second : shown)
            {
                assertTrue(width + ": " + first.getBounds() + " and " + second.getBounds(),
                    first == second || !first.getBounds().intersects(second.getBounds()));
            }
        }
    }

    @Test
    public void anUpdateKeepsTheSelectionTheGroupsAndTheScrollPosition()
    {
        ViewInput input = Samples.input().withSnapshot(Samples.large(400));
        open(900, 300, input);
        window.panel.setChoices(ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT));
        TreeItem folded = tree().getItem(1);
        send(tree(), SWT.DefaultSelection, folded);
        TreeItem chosen = tree().getItem(20).getItem(4);
        tree().setSelection(chosen);
        send(tree(), SWT.Selection, chosen);
        tree().setTopItem(tree().getItem(20));
        window.settle();
        MergedIssue before = window.panel.getSelectedIssue();
        String top = tree().getTopItem().getText();

        List<FileIssues> files = new ArrayList<>(Samples.large(400).files().values());
        files.add(Samples.file("src/CommonModules/А/Module.bsl", LiveState.NOT_ANALYSED, 0,
            List.of(Samples.server("src/CommonModules/А/Module.bsl", SonarSeverity.MAJOR, "Новое", 1, "Rule"))));
        window.panel.setInput(input.withSnapshot(Samples.snapshot(Samples.loaded(401), List.of(), files)));
        window.settle();

        assertEquals(before, window.panel.getSelectedIssue());
        assertEquals(1, tree().getSelectionCount());
        assertEquals(top, tree().getTopItem().getText());
        int collapsed = 0;
        for (TreeItem group : tree().getItems())
        {
            collapsed += group.getExpanded() ? 0 : 1;
        }
        assertEquals(1, collapsed);
    }

    @Test
    public void aSuppressedIssueGivesTheSelectionToItsNeighbour()
    {
        open(1200, 400, Samples.input());
        List<MergedIssue> rest = Samples.orders().issues().subList(1, 4);
        window.panel.setInput(Samples.input().withSnapshot(Samples.snapshot(Samples.loaded(5), List.of(),
            List.of(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 3, rest), Samples.order()))));
        assertEquals(53, window.panel.getSelectedIssue().issue().line());
    }

    /** On macOS the event of a row that was selected while the rows were replaced comes after the update. */
    @Test
    public void aLateEventAboutAnotherRowDoesNotMoveTheSelection()
    {
        open(1200, 400, Samples.input());
        List<MergedIssue> rest = Samples.orders().issues().subList(1, 4);
        window.panel.setInput(Samples.input().withSnapshot(Samples.snapshot(Samples.loaded(5), List.of(),
            List.of(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 3, rest), Samples.order()))));
        MergedIssue neighbour = window.panel.getSelectedIssue();
        assertEquals(53, neighbour.issue().line());

        send(tree(), SWT.Selection, tree().getItem(0).getItem(2));
        assertEquals(neighbour, window.panel.getSelectedIssue());
        send(tree(), SWT.Selection, null);
        assertEquals(neighbour, window.panel.getSelectedIssue());
        window.panel.setChoices(ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT));
        assertEquals(neighbour, window.panel.getSelectedIssue());
    }

    /** Changed code leaves its issue without a line, at the end of the group, until the module is checked. */
    @Test
    public void theNeighbourIsSelectedAfterAnIssueThatWasFixed()
    {
        open(1200, 400, Samples.input());
        window.panel.setChoices(ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT));
        List<MergedIssue> all = Samples.orders().issues();
        MergedIssue fixed = all.get(1);
        assertTrue(window.panel.reveal(IssueKey.of(fixed)));
        List<MergedIssue> rest = new ArrayList<>(all);
        rest.remove(fixed);
        List<MergedIssue> waiting = new ArrayList<>(rest);
        waiting.add(new MergedIssue(fixed.id(), fixed.path(), fixed.issue().movedTo(0, null, null), fixed.origin(),
            IssuePlace.UNKNOWN, fixed.analysedLine(), fixed.mergeRequestKey(), fixed.novelty(), fixed.stale()));
        showOrders(waiting);
        assertEquals(fixed.id(), window.panel.getSelectedIssue().id());
        showOrders(rest);
        assertEquals(all.get(2).id(), window.panel.getSelectedIssue().id());
    }

    private void showOrders(List<MergedIssue> issues)
    {
        window.panel.setInput(Samples.input().withSnapshot(Samples.snapshot(Samples.loaded(5), List.of(),
            List.of(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 0, issues), Samples.order()))));
    }

    @Test
    public void theCrossClearsTheSearch()
    {
        open(1200, 400, Samples.input());
        Text search = find(window.panel, Text.class).getFirst();
        search.setText("нет такого");
        search.notifyListeners(SWT.DefaultSelection, new Event());
        assertEquals("нет такого", search.getText());
        Event cross = new Event();
        cross.detail = SWT.ICON_CANCEL;
        window.run(Duration.ofSeconds(5), () -> window.panel.model().page() != null);
        search.notifyListeners(SWT.DefaultSelection, cross);
        assertEquals("", search.getText());
        assertNull("the list is back at once", window.panel.model().page());
    }

    /** The dark theme of EDT sets the colours of all texts when another part becomes active. */
    @Test
    public void theDescriptionKeepsItsColours()
    {
        open(1200, 400, Samples.input());
        StyledText text = find(window.panel, StyledText.class).stream().filter(Control::isVisible).findFirst()
            .orElseThrow();
        Color background = text.getBackground();
        text.setBackground(window.panel.getDisplay().getSystemColor(SWT.COLOR_DARK_RED));
        text.redraw();
        window.run(Duration.ofSeconds(5), () -> background.equals(text.getBackground()));
        assertEquals(background, text.getBackground());
    }

    @Test
    public void theSelectedIssueIsScrolledIntoViewAfterRegrouping()
    {
        open(900, 300, Samples.input());
        window.panel.setChoices(
            ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT).withGrouping(Grouping.RULE));
        window.settle();
        int bottom = tree().getSelection()[0].getBounds().y + tree().getItemHeight();
        assertTrue("" + bottom, bottom > 0 && bottom <= tree().getClientArea().height + 2);
    }

    @Test
    public void anIssueIsRevealedFromAnotherTab()
    {
        open(1200, 400, Samples.input());
        MergedIssue issue = Samples.goods().issues().get(1);
        assertTrue(window.panel.reveal(IssueKey.of(issue)));
        assertEquals(issue, window.panel.getSelectedIssue());
        assertEquals(IssuesTab.WHOLE_PROJECT, window.panel.getChoices().tab());
    }

    @Test
    public void aRevealedIssueIsNotHiddenByTheDetails()
    {
        open(590, 380, Samples.input());
        button("Подробности замечания").press();
        assertFalse(tree().isVisible());
        MergedIssue issue = Samples.orders().issues().get(1);
        assertTrue(window.panel.reveal(IssueKey.of(issue)));
        assertTrue(tree().isVisible());
        assertEquals(issue, window.panel.getSelectedIssue());
    }

    @Test
    public void theTooltipOfTheBranchTellsWhyItIsShown()
    {
        open(330, 400, Samples.input().withScopeNote("Показаны замечания ветки main"));
        assertTrue(buttons(window.panel).stream().map(Control::getToolTipText).filter(Objects::nonNull)
            .anyMatch(text -> text.endsWith("Остатки по складам\nПоказаны замечания ветки main.")));
    }

    @Test
    public void tenThousandRowsOpenWithoutAPause()
    {
        open(1200, 400, Samples.input());
        ViewInput large = Samples.input().withSnapshot(Samples.large(10_000));
        for (Grouping grouping : Grouping.values())
        {
            long start = System.nanoTime();
            window.panel.setChoices(
                ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT).withGrouping(grouping));
            window.panel.setInput(large);
            while (window.display.readAndDispatch())
            {
                continue;
            }
            Duration spent = Duration.ofNanos(System.nanoTime() - start);
            assertTrue(grouping + " took " + spent, spent.compareTo(OPEN_BOUND) < 0);
        }
    }

    @Test
    public void tenThousandModulesDoNotCreateAllRows() throws ReflectiveOperationException
    {
        ViewChoices whole = ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT);
        ViewInput large = Samples.input().withSnapshot(Samples.large(10_000, 1));
        open(1200, 400, Samples.input());
        window.panel.setChoices(whole);
        long start = System.nanoTime();
        window.panel.setInput(large);
        int created = rows();
        assertTrue("first opening created " + created, created < 1000);
        MergedIssue far = window.panel.model().list().groups().get(7000).issues().getFirst();
        assertTrue(window.panel.reveal(IssueKey.of(far)));
        List<FileIssues> files = new ArrayList<>(large.snapshot().files().values());
        files.removeLast();
        window.panel.setInput(large.withSnapshot(Samples.snapshot(Samples.loaded(9999), List.of(), files)));
        created = rows();
        assertTrue("an update with an expanded module created " + created, created < 1000);
        assertEquals(far, window.panel.getSelectedIssue());
        window.panel.setChoices(window.panel.getChoices().withSearch("модуля 7"));
        while (window.display.readAndDispatch())
        {
            continue;
        }
        Duration spent = Duration.ofNanos(System.nanoTime() - start);
        assertTrue("took " + spent, spent.compareTo(OPEN_BOUND) < 0);
    }

    @Test
    public void aHugeFlatListHasFewRowsAndShowsMoreOnRequest()
    {
        ViewChoices whole = ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT);
        ViewInput large = Samples.input().withSnapshot(Samples.large(50_000));
        open(1200, 400, Samples.input());
        window.panel.setChoices(whole.withGrouping(Grouping.NONE));
        window.panel.setInput(large);
        window.panel.setChoices(whole.withGrouping(Grouping.SEVERITY).withGrouping(Grouping.NONE));
        window.settle();
        List<MergedIssue> all = window.panel.model().list().groups().getFirst().issues();
        assertEquals(50_000, all.size());
        assertTrue("" + tree().getItemCount(), tree().getItemCount() <= 2002);

        MergedIssue far = all.get(30_000);
        assertTrue(window.panel.reveal(IssueKey.of(far)));
        window.settle();
        assertEquals(far, window.panel.getSelectedIssue());
        assertEquals(1002, tree().getItemCount());
        TreeItem chosen = tree().getSelection()[0];
        assertTrue(chosen.getText(), chosen.getText().startsWith("Замечание"));
        int bottom = chosen.getBounds().y + tree().getItemHeight();
        assertTrue("" + bottom, bottom > 0 && bottom <= tree().getClientArea().height + 2);

        window.panel.setInput(large.withSnapshot(Samples.large(49_990)));
        window.settle();
        assertEquals("an update keeps the place", far.id(), window.panel.getSelectedIssue().id());
        assertTrue("" + tree().getItemCount(), tree().getItemCount() <= 2002);

        all = window.panel.model().list().groups().getFirst().issues();
        TreeItem later = tree().getItem(tree().getItemCount() - 1);
        tree().showItem(later);
        window.settle();
        assertTrue(later.getText(), later.getText().startsWith("Показать следующие"));
        int last = all.indexOf(issueAbove(later));
        tree().setSelection(later);
        send(tree(), SWT.Selection, later);
        assertNull("this row is not an issue", window.panel.getSelectedIssue());
        window.panel.setInput(large.withSnapshot(Samples.large(49_980)));
        window.settle();
        later = tree().getSelection()[0];
        assertTrue(later.getText(), later.getText().startsWith("Показать следующие"));
        assertNull("an update does not select an issue instead", window.panel.getSelectedIssue());
        all = window.panel.model().list().groups().getFirst().issues();
        last = all.indexOf(issueAbove(later));
        send(tree(), SWT.DefaultSelection, later);
        window.settle();
        assertEquals(all.get(last + 1), window.panel.getSelectedIssue());
        assertTrue("" + tree().getItemCount(), tree().getItemCount() <= 2002);
        assertTrue(window.actions.isEmpty());

        TreeItem earlier = tree().getItem(0);
        tree().showItem(earlier);
        window.settle();
        assertTrue(earlier.getText(), earlier.getText().startsWith("Показать предыдущие"));
        send(tree(), SWT.DefaultSelection, earlier);
        window.settle();
        assertTrue(all.indexOf(window.panel.getSelectedIssue()) < last);
    }

    @Test
    public void aLaterChoiceCancelsARequestToShowMore()
    {
        ViewChoices whole = ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT);
        open(1200, 400, Samples.input().withSnapshot(Samples.large(50_000)));
        window.panel.setChoices(whole.withGrouping(Grouping.NONE));
        window.settle();
        List<MergedIssue> all = window.panel.model().list().groups().getFirst().issues();
        assertTrue(window.panel.reveal(IssueKey.of(all.get(5000))));
        window.settle();
        send(tree(), SWT.DefaultSelection, tree().getItem(1001));
        assertTrue(window.panel.reveal(IssueKey.of(all.get(30_000))));
        window.settle();
        assertEquals(all.get(30_000), window.panel.getSelectedIssue());
        assertEquals(1002, tree().getItemCount());
    }

    @Test
    public void manyExpandedModulesHaveAFixedNumberOfRows()
    {
        open(1200, 400, Samples.input());
        ViewInput large = Samples.input().withSnapshot(Samples.large(50_000, 100));
        window.panel.setInput(large);
        window.panel.setChoices(ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT));
        ViewChoices expanded = window.panel.getChoices();
        for (IssueGroup group : window.panel.model().list().groups())
        {
            expanded = expanded.withExpansion(group.key(), true);
        }
        window.panel.setChoices(expanded);
        window.settle();
        checkRows();
        TreeItem last = tree().getItem(499);
        assertEquals(1, last.getItemCount());
        tree().showItem(last.getItem(0));
        window.settle();
        send(tree(), SWT.DefaultSelection, last.getItem(0));
        window.settle();
        assertEquals(window.panel.model().list().groups().getLast().issues().getFirst(),
            window.panel.getSelectedIssue());
        assertEquals(100, last.getItemCount());
        checkRows();
        window.panel.setInput(large.withSnapshot(Samples.large(49_900, 100)));
        window.settle();
        checkRows();
    }

    private void checkRows()
    {
        int rows = tree().getItemCount();
        for (TreeItem group : tree().getItems())
        {
            rows += group.getItemCount();
        }
        assertTrue("" + rows, rows <= 3002);
    }

    /** The issue of the row before a row, found by selecting it. */
    private MergedIssue issueAbove(TreeItem item)
    {
        TreeItem above = tree().getItem(tree().indexOf(item) - 1);
        tree().setSelection(above);
        send(tree(), SWT.Selection, above);
        return window.panel.getSelectedIssue();
    }

    @Test
    public void aHugeGroupGetsAPartOfItsRowsWhenItIsUnfolded()
    {
        ViewChoices whole = ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT);
        open(1200, 400, Samples.input().withSnapshot(Samples.large(50_000)));
        window.panel.setChoices(whole.withGrouping(Grouping.SEVERITY));
        window.settle();
        for (TreeItem group : tree().getItems())
        {
            if (group.getExpanded())
            {
                send(tree(), SWT.DefaultSelection, group);
            }
        }
        window.settle();
        List<IssueGroup> groups = window.panel.model().list().groups();
        assertTrue(groups.size() > 1);
        TreeItem first = tree().getItem(0);
        assertEquals("only the sign to unfold it", 1, first.getItemCount());

        send(tree(), SWT.DefaultSelection, first);
        window.settle();
        assertTrue(first.getExpanded());
        assertEquals(1001, first.getItemCount());
        assertTrue(first.getItem(0).getText(), first.getItem(0).getText().startsWith("Замечание"));

        MergedIssue far = groups.getFirst().issues().get(5000);
        assertTrue(window.panel.reveal(IssueKey.of(far)));
        window.settle();
        assertEquals(far, window.panel.getSelectedIssue());
        assertEquals(1002, first.getItemCount());
        assertTrue(first.getItem(0).getText(), first.getItem(0).getText().startsWith("Показать предыдущие"));

        send(tree(), SWT.DefaultSelection, first);
        window.settle();
        assertFalse(first.getExpanded());
        assertEquals("a folded group gives its rows back", 1, first.getItemCount());
        assertNull(window.panel.getSelectedIssue());
    }

    /** The rows the tree of GTK created an object for. */
    private int rows() throws ReflectiveOperationException
    {
        Field items = Tree.class.getDeclaredField("items");
        items.setAccessible(true);
        return (int)Stream.of((TreeItem[])items.get(tree())).filter(Objects::nonNull).count();
    }

    @Test
    public void equalIssuesOfTwoModulesAreNotMixedUp()
    {
        List<MergedIssue> twins = Samples.twins();
        ViewInput input = Samples.input().withSnapshot(Samples.snapshot(Samples.loaded(2), List.of(),
            List.of(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 0, twins.subList(0, 1)),
                Samples.file(Samples.ORDER, LiveState.COMPLETE, 0, twins.subList(1, 2)))));
        open(1200, 400, input);
        for (MergedIssue twin : twins)
        {
            assertTrue(window.panel.reveal(IssueKey.of(twin)));
            assertEquals(twin, window.panel.getSelectedIssue());
            window.panel.setInput(input.withSnapshot(Samples.snapshot(Samples.loaded(3), List.of(),
                List.of(Samples.goods(), input.snapshot().files().get(Samples.ORDERS),
                    input.snapshot().files().get(Samples.ORDER)))));
            window.panel.setChoices(ViewChoices.DEFAULT.withGrouping(Grouping.RULE));
            assertEquals(twin, window.panel.getSelectedIssue());
            window.panel.setChoices(ViewChoices.DEFAULT);
            window.panel.setInput(input);
            assertEquals(twin, window.panel.getSelectedIssue());
        }
    }

    @Test
    public void theGroupOfTheSelectedIssueIsExpanded()
    {
        ViewChoices whole = ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT);
        open(1200, 400, Samples.input().withSnapshot(Samples.large(1000)));
        window.panel.setChoices(whole.withGrouping(Grouping.NONE));
        TreeItem chosen = tree().getItem(500);
        tree().setSelection(chosen);
        send(tree(), SWT.Selection, chosen);
        MergedIssue issue = window.panel.getSelectedIssue();
        window.panel.setChoices(whole);
        window.settle();
        assertEquals(issue, window.panel.getSelectedIssue());
        assertEquals(1, tree().getSelectionCount());
        TreeItem group = tree().getSelection()[0].getParentItem();
        assertTrue(group.getExpanded());
        assertEquals(1, window.panel.getChoices().expansion().size());

        send(tree(), SWT.DefaultSelection, group);
        assertFalse(group.getExpanded());
        assertNull("a hidden row is not selected", window.panel.getSelectedIssue());
        window.panel.setInput(Samples.input().withSnapshot(Samples.large(990)));
        assertNull("an update does not open the group again", window.panel.getSelectedIssue());
        assertEquals(1, tree().getSelectionCount());
    }

    @Test
    public void theProgressMovesOnlyWhileItIsVisible()
    {
        ViewInput loading = Samples.input().withSnapshot(null).withProgress(new RefreshProgress(0, 0));
        open(590, 380, loading);
        PagePane.ThinProgress bar = find(window.panel, PagePane.ThinProgress.class).getFirst();
        checkMoves(bar);
        window.panel.setInput(Samples.input());
        window.settle();
        int stopped = bar.phase();
        window.settle();
        assertEquals(stopped, bar.phase());
        window.panel.setInput(loading);
        checkMoves(find(window.panel, PagePane.ThinProgress.class).getFirst());
    }

    @Test
    public void theProgressOfACheckLeavesTheListAlone()
    {
        ViewInput input = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER);
        open(1200, 400, input.withProgress(new RefreshProgress(0, 0)));
        window.settle();
        AtomicInteger read = new AtomicInteger();
        tree().addListener(SWT.SetData, _ -> read.incrementAndGet());
        window.panel.setInput(
            input.withProgress(new RefreshProgress(665, 2184, false, null, null, CheckStage.analyzing(5))));
        window.settle();
        assertEquals("no row is read again", 0, read.get());
        assertEquals("Проверено 665 из 2184 модулей, осталось около 5 минут", window.panel.model().header().state());
        assertEquals(47, window.panel.getSelectedIssue().issue().line());
        window.panel.setInput(input);
        assertFalse(window.panel.model().header().refreshing());
    }

    /** A click on the cross must not hit the settings because the text of the progress got shorter. */
    @Test
    public void theButtonsOfTheHeaderStayThroughoutACheck()
    {
        ViewInput input = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER);
        List<ViewInput> stages = Stream.of(new RefreshProgress(37, 2184, false, null, null, CheckStage.analyzing(5)),
            new RefreshProgress(1445, 2184, false, null, null, CheckStage.analyzing(1)),
            new RefreshProgress(2091, 2184, false, null, null, CheckStage.LAST_FILES),
            new RefreshProgress(0, 0, false, null, null, CheckStage.LISTING), RefreshProgress.STOPPING,
            new RefreshProgress(0, 0)).map(input::withProgress).toList();
        open(700, 400, input.withProgress(new RefreshProgress(0, 0)));
        HeaderBar header = find(window.panel, HeaderBar.class).getFirst();
        for (int width = 700; width >= 270; width -= 10)
        {
            window.shell.setSize(width, 400);
            window.settle();
            List<Rectangle> places = runButtons(header);
            for (ViewInput stage : stages)
            {
                window.panel.setInput(stage);
                assertEquals(width + " " + stage.progress(), places, runButtons(header));
            }
        }
    }

    /** The places of the button that cancels and of the settings, after the selectors of the header. */
    private static List<Rectangle> runButtons(HeaderBar header)
    {
        return buttons(header).stream().skip(2).map(Control::getBounds).toList();
    }

    /** The catalogue may be read while a check runs, and the view hears of both at once. */
    @Test
    public void rulesThatBecameKnownAreShownWithTheNextProgress()
    {
        AtomicReference<RuleTexts> known = new AtomicReference<>(RuleTexts.of(List.of()));
        RuleTexts rules = new RuleTexts()
        {
            @Override
            public Optional<DiagnosticsCatalog.Entry> find(String rule)
            {
                return known.get().find(rule);
            }

            @Override
            public Object revision()
            {
                return known.get();
            }
        };
        ViewInput input = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER);
        window = new PanelShell(1200, 400, input.withProgress(new RefreshProgress(1, 2184)), rules);
        window.panel.setChoices(ViewChoices.DEFAULT.withGrouping(Grouping.RULE));
        IssueList before = window.panel.model().list();
        window.panel.setInput(input.withProgress(new RefreshProgress(2, 2184)));
        assertSame(before, window.panel.model().list());
        known.set(Samples.rules());
        window.panel.setInput(input.withProgress(new RefreshProgress(3, 2184)));
        assertNotEquals("the groups have their names", before, window.panel.model().list());
    }

    private void checkMoves(PagePane.ThinProgress bar)
    {
        int before = bar.phase();
        window.run(Duration.ofSeconds(5), () -> bar.phase() != before);
        int next = bar.phase();
        window.run(Duration.ofSeconds(5), () -> bar.phase() != next);
        assertTrue(before != next && next != bar.phase());
    }

    @Test
    public void aBusyClipboardIsReleasedAndNotAnError()
    {
        open(590, 380, Samples.input());
        Clipboard busy = new Clipboard(window.display)
        {
            @Override
            protected void checkSubclass()
            {
                // The test replaces the native call.
            }

            @Override
            public void setContents(Object[] data, Transfer[] types)
            {
                throw new SWTError(DND.ERROR_CANNOT_SET_CLIPBOARD, "held by another program");
            }
        };
        assertFalse(IssuesPanel.copy(busy, "text"));
        assertTrue(busy.isDisposed());
    }

    @Test
    public void aLowPaneScrollsTheTextBelowTheButtons()
    {
        open(650, 270, Samples.input());
        button("Подробности замечания").press();
        window.settle();
        DetailsPane pane = find(window.panel, DetailsPane.class).getFirst();
        StyledText text = find(pane, StyledText.class).getFirst();
        FlatButton open = button("Перейти к строке");
        assertTrue(open.getParent().getBounds().y < text.getBounds().y);
        assertTrue("some lines are visible: " + text.getSize(), text.getSize().y >= 2 * text.getLineHeight());
        assertFalse(button("Назад к списку").getBounds().intersects(find(pane, Label.class).getFirst().getBounds()));
        assertTrue(text.getBounds().y + text.getSize().y <= pane.getClientArea().height);
        assertTrue(text.getText(), text.getText().startsWith("Общий модуль ЗаказыСервер\nКритичное, строка 47"));
        assertTrue(text.getText(), text.getText().contains("обращается к базе"));
    }

    @Test
    public void manyBranchesAreFilteredByAnyWordAndKeepTheirOrder()
    {
        open(590, 380, Samples.input());
        List<ScopeOption> scopes = List.of(ScopeOption.mergeRequest("a", "148", "Склад"),
            ScopeOption.mergeRequest("b", "99", "Остатки по складам"), ScopeOption.branch("c", "main"));
        ScopeChooser.Words words = new ScopeChooser.Words();
        words.setFilter(" складам 99 ", true, false);
        assertEquals(List.of("b"), scopes.stream().filter(words::match).map(ScopeOption::id).toList());
        words.setFilter("", true, false);
        assertTrue(scopes.stream().allMatch(words::match));

        // The table itself is filled only in a running workbench.
        ScopeChooser chooser = new ScopeChooser(window.shell, scopes, scopes.get(1));
        chooser.create();
        for (int i = 0; i < scopes.size(); i++)
        {
            assertEquals(scopes.get(i), chooser.getFoldedElements(i)[0]);
        }
        chooser.setFilter("99");
        assertEquals(scopes.get(1), chooser.getFoldedElements(0)[0]);
        chooser.close();
    }

    @Test
    public void theDescriptionEndsWithAWholeLine()
    {
        open(590, 380, Samples.input());
        button("Подробности замечания").press();
        StyledText text = find(find(window.panel, DetailsPane.class).getFirst(), StyledText.class).getFirst();
        int cut = 0;
        for (int height = 300; height < 520; height += 7)
        {
            window.shell.setSize(590, height);
            window.settle();
            int visible = text.getSize().y;
            TreeSet<Integer> ends = new TreeSet<>();
            for (int offset = 0; offset < text.getCharCount(); offset++)
            {
                Rectangle bounds = text.getTextBounds(offset, offset);
                ends.add(bounds.y + bounds.height + text.getTopPixel());
            }
            assertTrue(height + ": " + visible + " is not the end of a line, " + ends,
                visible == 0 || ends.contains(visible) || visible > ends.last());
            cut += visible < ends.last() ? 1 : 0;
        }
        assertTrue("some heights are too small for the whole text", cut > 0);
    }

    private static void send(Tree tree, int type, TreeItem item)
    {
        Event event = new Event();
        event.item = item;
        tree.notifyListeners(type, event);
    }

    private FlatButton button(String text)
    {
        return buttons(window.panel).stream().filter(button -> button.text().equals(text)).findFirst()
            .orElseThrow(() -> new AssertionError(text));
    }

    private static List<FlatButton> buttons(Composite parent)
    {
        return find(parent, FlatButton.class);
    }

    private static <T extends Control> List<T> find(Composite parent, Class<T> type)
    {
        List<T> found = new ArrayList<>();
        for (Control child : parent.getChildren())
        {
            if (type.isInstance(child))
            {
                found.add(type.cast(child));
            }
            if (child instanceof Composite composite)
            {
                found.addAll(find(composite, type));
            }
        }
        return found;
    }
}
