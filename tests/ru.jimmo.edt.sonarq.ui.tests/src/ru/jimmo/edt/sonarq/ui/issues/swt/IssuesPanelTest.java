/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.issues.ConnectionStatus;
import ru.jimmo.edt.sonarq.ui.issues.Grouping;
import ru.jimmo.edt.sonarq.ui.issues.IssuesTab;
import ru.jimmo.edt.sonarq.ui.issues.RussianTexts;
import ru.jimmo.edt.sonarq.ui.issues.Samples;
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
        assertTrue(window.panel.reveal(issue.id()));
        assertEquals(issue, window.panel.getSelectedIssue());
        assertEquals(IssuesTab.WHOLE_PROJECT, window.panel.getChoices().tab());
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
