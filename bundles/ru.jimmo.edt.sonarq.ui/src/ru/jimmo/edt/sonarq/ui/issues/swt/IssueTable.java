/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeColumn;
import org.eclipse.swt.widgets.TreeItem;

import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.ui.issues.ColumnPlan;
import ru.jimmo.edt.sonarq.ui.issues.ColumnPlan.Column;
import ru.jimmo.edt.sonarq.ui.issues.GroupLine;
import ru.jimmo.edt.sonarq.ui.issues.Grouping;
import ru.jimmo.edt.sonarq.ui.issues.IssueGroup;
import ru.jimmo.edt.sonarq.ui.issues.IssueKey;
import ru.jimmo.edt.sonarq.ui.issues.IssueList;
import ru.jimmo.edt.sonarq.ui.issues.IssueList.Position;
import ru.jimmo.edt.sonarq.ui.issues.IssuesMessages;
import ru.jimmo.edt.sonarq.ui.issues.ListWindows;
import ru.jimmo.edt.sonarq.ui.issues.OriginKind;
import ru.jimmo.edt.sonarq.ui.issues.RowTexts;
import ru.jimmo.edt.sonarq.ui.issues.RowWindow;
import ru.jimmo.edt.sonarq.ui.issues.SeverityGroup;
import ru.jimmo.edt.sonarq.ui.issues.TextCut;

/**
 * The list of issues: a virtual tree that asks for the texts of a row when the row becomes visible. The
 * selection, the expanded groups and the scroll position survive an update of the data. Only a part of a long list has
 * rows, see {@link ListWindows}; a row before and a row after this part show more of it.
 */
final class IssueTable
{
    /** Receives what the user does with the rows. */
    interface Handler
    {
        /** The selected issue changed; {@code null} for a group or nothing. */
        void selected(MergedIssue issue);

        void opened(MergedIssue issue);

        void expansionChanged(String group, boolean expanded);

        void copyWanted();
    }

    /** Why the rows change: it decides which row is selected afterwards. */
    enum Change
    {
        /** New data for the same view: a vanished row is replaced by its neighbour. */
        DATA,
        /** The user looks at something else: the selected issue stays selected if it is there. */
        VIEW
    }

    /**
     * A row that stands for the rest of a list.
     *
     * @param group the key of the group whose rest it is, {@code null} for the top level
     * @param direction {@link RowWindow#EARLIER} or {@link RowWindow#LATER}
     */
    private record More(String group, int direction)
    {
    }

    /** The width to plan the columns for until the real one is known. */
    private static final int INITIAL_WIDTH = 600;

    /** The index of the only column that is always there. */
    private static final int MESSAGE = 0;

    private static final int CELL_PADDING = 18;

    private static final int ICON_COLUMN = 32;

    private static final int MODULE_COLUMN = 260;

    private static final int RULE_COLUMN = 210;

    /** The expander, the icon and the gaps before the message of a row. */
    private static final int ROW_INDENT = 66;

    private static final int ROW_PADDING = 7;

    /** How long the width has to stay the same before columns appear or disappear, in milliseconds. */
    private static final int RESIZE_PAUSE = 150;

    private final Tree tree;

    private final IssueIcons icons;

    private final Handler handler;

    private final Function<MergedIssue, RowTexts> texts;

    private IssueList list = IssueList.EMPTY;

    /** Which parts of the list have rows. */
    private ListWindows windows = new ListWindows(IssueList.EMPTY);

    private ColumnPlan plan;

    /** One object, so that starting its timer again replaces the earlier start. */
    private final Runnable resizeSettled = this::fitColumns;

    /**
     * Whether the columns have to be fitted once more when the changed rows are painted. A vertical scroll bar that
     * comes or goes with the rows takes its room from them, and on macOS nobody tells it: there is no resize event.
     */
    private boolean fitWanted;

    /** The plan the texts of the rows were cut for at last, {@code null} before the first one. */
    private ColumnPlan filledPlan;

    /** What the columns of the tree show, in their order. */
    private List<Column> columns = List.of(Column.values());

    private Palette palette;

    private MergedIssue selected;

    /** The place of the selected issue, or of the one next to a selected row that shows more. */
    private Position selectedPosition;

    /** The key of the group and the row the selected issue had while its place in the code was known. */
    private String knownGroup;

    private int knownRow;

    /** The key of the selected group, {@code null} when an issue or nothing is selected. */
    private String selectedGroup;

    /** The selected row that shows more, {@code null} for another row. */
    private More selectedMore;

    /** Counts what makes a request to show more outdated: other rows or another selection. */
    private int revision;

    /**
     * @param parent the parent, not {@code null}
     * @param icons the icons, not {@code null}
     * @param texts gives the texts of a row, not {@code null}
     * @param handler receives what the user does, not {@code null}
     */
    IssueTable(Composite parent, IssueIcons icons, Function<MergedIssue, RowTexts> texts, Handler handler)
    {
        this.icons = icons;
        this.texts = texts;
        this.handler = handler;
        tree = new Tree(parent, SWT.VIRTUAL | SWT.FULL_SELECTION | SWT.SINGLE | SWT.V_SCROLL);
        // With all of them from the beginning GTK has room for the texts of every column.
        columns.forEach(_ -> addColumn());
        palette = Palette.of(tree);
        applyColumns(ColumnPlan.compute(INITIAL_WIDTH, Grouping.MODULE, needs()));
        tree.addListener(SWT.SetData, this::fill);
        tree.addListener(SWT.MeasureItem, event -> event.height = Math.max(event.height, rowHeight(event.gc)));
        tree.addListener(SWT.EraseItem, this::erase);
        tree.addListener(SWT.PaintItem, this::paint);
        tree.addListener(SWT.Paint, _ -> fitAfterPaint());
        tree.addListener(SWT.Resize, _ -> resized());
        tree.addListener(SWT.Selection, event -> selectionReported((TreeItem)event.item));
        tree.addListener(SWT.DefaultSelection, event -> activate((TreeItem)event.item));
        tree.addListener(SWT.Expand, event -> expanding((TreeItem)event.item));
        tree.addListener(SWT.Collapse, event -> expansionChanged((TreeItem)event.item, false));
        tree.addListener(SWT.MouseMove, event -> showHint(hint(new Point(event.x, event.y))));
        tree.addListener(SWT.KeyDown, event ->
        {
            if (event.stateMask == SWT.MOD1 && Character.toLowerCase(event.keyCode) == 'c')
            {
                handler.copyWanted();
            }
        });
        tree.getAccessible().addAccessibleListener(new AccessibleAdapter()
        {
            @Override
            public void getName(AccessibleEvent event)
            {
                if (event.childID == ACC.CHILDID_SELF)
                {
                    event.result = IssuesMessages.List_Name;
                }
            }
        });
    }

    Tree control()
    {
        return tree;
    }

    MergedIssue selected()
    {
        return selected;
    }

    void apply(Palette newPalette)
    {
        palette = newPalette;
        tree.clearAll(true);
    }

    /**
     * Shows other rows.
     *
     * @param newList the rows, not {@code null}
     * @param change why they change, not {@code null}
     */
    void show(IssueList newList, Change change)
    {
        if (newList.equals(list))
        {
            tree.clearAll(true);
            return;
        }
        Object top = change == Change.DATA ? identity(tree.getItemCount() > 0 ? tree.getTopItem() : null) : null;
        boolean firstRows = list.groups().isEmpty();
        boolean columnsChanged = newList.grouping() != list.grouping();
        list = newList;
        windows = change == Change.DATA ? windows.following(list) : new ListWindows(list);
        Position topPlace = placeOf(top);
        boolean keepsMore = change == Change.DATA && keepsMore(topPlace);
        Position wanted = keepsMore ? null : wanted(change);
        // Without room for both the list stays where the user looks, and the selection has no row for a while.
        windows.reveal(topPlace, wanted);
        revision++;
        fitWanted = true;
        tree.setRedraw(false);
        try
        {
            tree.removeAll();
            if (columnsChanged)
            {
                fitColumns();
            }
            createRows();
            if (keepsMore)
            {
                TreeItem more = moreItem();
                tree.setSelection(more);
                remember(more);
            }
            else
            {
                reselect(wanted);
            }
            scrollTo(topPlace);
        }
        finally
        {
            tree.setRedraw(true);
        }
        if (change == Change.VIEW || firstRows)
        {
            // The new size of the tree is known only after the layout.
            IssueList shown = list;
            tree.getDisplay().asyncExec(() -> scrollToSelection(shown));
        }
    }

    private boolean flat()
    {
        return list.flat();
    }

    private void createRows()
    {
        RowWindow root = windows.root();
        tree.setItemCount(root.rows());
        for (int i = root.start(); !flat() && i < root.end(); i++)
        {
            boolean expanded = list.groups().get(i).expanded();
            if (windows.complete() || expanded)
            {
                // Asking the tree for all its roots would create every one of them.
                TreeItem item = tree.getItem(root.row(i));
                if (expanded)
                {
                    setExpanded(item, i, true);
                }
                else
                {
                    item.setItemCount(rows(i));
                }
            }
        }
    }

    /** The number of rows in a group. A folded group of a long list has only one, for the sign that unfolds it. */
    private int rows(int group)
    {
        RowWindow window = windows.group(group);
        return window != null ? window.rows() : 1;
    }

    /**
     * Folds or unfolds a group. Its texts are set before: on macOS setExpanded marks the row of a virtual tree as
     * filled, and the tree never asks for its texts afterwards.
     */
    private void setExpanded(TreeItem item, int group, boolean expanded)
    {
        if (expanded)
        {
            windows.open(group);
        }
        fillGroup(item, group);
        if (expanded)
        {
            clearRows(item);
        }
        item.setExpanded(expanded);
    }

    /** The rows of a group show other issues than before. */
    private void clearRows(TreeItem group)
    {
        if (!windows.complete())
        {
            group.clearAll(false);
        }
    }

    /** The place to select after the rows changed, {@code null} for none. */
    private Position wanted(Change change)
    {
        int group = change == Change.DATA && selected == null ? indexOfGroup(selectedGroup) : -1;
        if (group >= 0)
        {
            return new Position(group, -1);
        }
        Optional<Position> position = list.find(selected != null ? IssueKey.of(selected) : null);
        if (position.isEmpty() && change == Change.DATA && selectedPosition != null)
        {
            position = list.nearest(formerPosition());
        }
        if (position.isEmpty() && !list.groups().isEmpty() && list.groups().getFirst().expanded())
        {
            position = Optional.of(new Position(0, 0));
        }
        return position.orElse(null);
    }

    private void reselect(Position position)
    {
        selectedMore = null;
        if (position != null && position.row() < 0)
        {
            if (windows.contains(position))
            {
                tree.setSelection(item(position));
            }
            return;
        }
        MergedIssue before = selected;
        selected = position != null ? list.at(position) : null;
        selectedPosition = position;
        rememberPlace();
        selectedGroup = null;
        if (position != null && windows.contains(position))
        {
            expand(position);
            tree.setSelection(item(position));
        }
        if (selected == null || !selected.equals(before))
        {
            handler.selected(selected);
        }
    }

    /**
     * An issue whose code has just been changed waits for its check at the end of the group. When it goes, the next
     * selection is the neighbour of its former row.
     */
    private void rememberPlace()
    {
        if (selected != null && selectedPosition != null && selected.place() != IssuePlace.UNKNOWN)
        {
            knownGroup = list.groups().get(selectedPosition.group()).key();
            knownRow = selectedPosition.row();
        }
        else if (selected == null || selectedPosition == null)
        {
            knownGroup = null;
        }
    }

    /** The groups may have changed places meanwhile. */
    private Position formerPosition()
    {
        for (int i = 0; knownGroup != null && i < list.groups().size(); i++)
        {
            if (list.groups().get(i).key().equals(knownGroup))
            {
                return new Position(i, knownRow);
            }
        }
        return selectedPosition;
    }

    /** Makes the row at a position visible. */
    private void expand(Position position)
    {
        if (!flat() && !list.groups().get(position.group()).expanded())
        {
            TreeItem group = item(new Position(position.group(), -1));
            setExpanded(group, position.group(), true);
            expansionChanged(group, true);
        }
    }

    /**
     * Selects an issue and scrolls to it.
     *
     * @param key its key, not {@code null}
     * @return whether the list contains it
     */
    boolean select(IssueKey key)
    {
        Optional<Position> position = list.find(key);
        if (position.isEmpty())
        {
            return false;
        }
        revision++;
        reveal(position.get());
        TreeItem item = item(position.get());
        tree.setSelection(item);
        tree.showItem(item);
        userSelected(item);
        return true;
    }

    /** Gives a row to an issue of the shown list and unfolds its group. */
    private void reveal(Position position)
    {
        if (!windows.contains(position))
        {
            RowWindow root = windows.root();
            Map<Integer, RowWindow> open = windows.openGroups();
            windows.reveal(position, null);
            tree.setRedraw(false);
            try
            {
                showChanges(root, open);
            }
            finally
            {
                tree.setRedraw(true);
            }
        }
        expand(position);
    }

    /** Gives the tree the rows of the windows after some of them changed. */
    private void showChanges(RowWindow rootBefore, Map<Integer, RowWindow> openBefore)
    {
        fitWanted = true;
        if (!rootBefore.equals(windows.root()))
        {
            changeRoot();
        }
        else
        {
            windows.changedSince(openBefore).forEach(group -> changeRows(group.intValue()));
        }
    }

    /** The window of the top level moved. */
    private void changeRoot()
    {
        if (flat())
        {
            tree.setItemCount(windows.root().rows());
            tree.clearAll(false);
        }
        else
        {
            // The rows of the groups cannot be used again: some of them are expanded.
            tree.removeAll();
            createRows();
        }
    }

    /** The window of a group moved, opened or closed. */
    private void changeRows(int group)
    {
        TreeItem item = item(new Position(group, -1));
        item.setItemCount(rows(group));
        clearRows(item);
    }

    /** Shows more of the list instead of the row that stands for it, and selects the first new row. */
    private void showMore(TreeItem item)
    {
        TreeItem parent = item.getParentItem();
        int group = parent != null ? index(parent) : -1;
        Position top = place(tree.getTopItem());
        RowWindow root = windows.root();
        Map<Integer, RowWindow> open = windows.openGroups();
        int element = windows.page(group, index(item) == RowWindow.LATER);
        Position first = parent == null && !flat() ? new Position(element, -1)
            : new Position(Math.max(0, group), element);
        tree.setRedraw(false);
        try
        {
            showChanges(root, open);
            tree.setSelection(item(first));
            scrollTo(top);
        }
        finally
        {
            tree.setRedraw(true);
        }
        tree.showItem(item(first));
        userSelected(item(first));
    }

    /** The row at a place that has one. */
    private TreeItem item(Position position)
    {
        if (flat())
        {
            return tree.getItem(windows.root().row(position.row()));
        }
        TreeItem group = tree.getItem(windows.root().row(position.group()));
        return position.row() < 0 ? group : group.getItem(windows.group(position.group()).row(position.row()));
    }

    /** What a row shows, in a form that can be found again after the data changed. */
    private Object identity(TreeItem item)
    {
        Position place = item != null && !item.isDisposed() ? place(item) : null;
        if (place == null)
        {
            return null;
        }
        return place.row() < 0 ? list.groups().get(place.group()).key() : IssueKey.of(list.at(place));
    }

    /** The place of what {@link #identity} found, {@code null} when it is gone or folded. */
    private Position placeOf(Object identity)
    {
        if (identity instanceof IssueKey key)
        {
            return list.find(key).filter(position -> flat() || list.groups().get(position.group()).expanded())
                .orElse(null);
        }
        int group = indexOfGroup(identity);
        return group >= 0 ? new Position(group, -1) : null;
    }

    private void scrollTo(Position top)
    {
        if (top == null)
        {
            return;
        }
        if (windows.contains(top))
        {
            tree.setTopItem(item(top));
        }
        else if (tree.getSelectionCount() > 0)
        {
            tree.showItem(tree.getSelection()[0]);
        }
    }

    /** The index of the group with a key, {@code -1} when there is none. */
    private int indexOfGroup(Object key)
    {
        for (int i = 0; key != null && !flat() && i < list.groups().size(); i++)
        {
            if (list.groups().get(i).key().equals(key))
            {
                return i;
            }
        }
        return -1;
    }

    /** Shows the beginning of the list, or the selected row when it is farther down. */
    private void scrollToSelection(IssueList shown)
    {
        if (tree.isDisposed() || list != shown || tree.getItemCount() == 0)
        {
            return;
        }
        TreeItem[] selection = tree.getSelection();
        int rows = selection.length > 0 && selectedPosition != null ? rowsUpTo(selectedPosition) : 0;
        if (rows * tree.getItemHeight() > tree.getClientArea().height)
        {
            tree.showItem(selection[0]);
        }
        else
        {
            tree.setTopItem(tree.getItem(0));
        }
    }

    /** The number of visible rows from the beginning of the list to a row, including it. */
    private int rowsUpTo(Position position)
    {
        RowWindow root = windows.root();
        if (flat())
        {
            return root.row(position.row()) + 1;
        }
        int rows = root.row(position.group()) + 1;
        for (int i = root.start(); i < position.group(); i++)
        {
            rows += list.groups().get(i).expanded() ? rows(i) : 0;
        }
        RowWindow window = windows.group(position.group());
        return rows + (window != null ? window.row(position.row()) + 1 : 0);
    }

    /** What a row shows: the index of a group or of an issue in its group, or one of the constants for the rest. */
    private int index(TreeItem item)
    {
        TreeItem parent = item.getParentItem();
        if (parent == null)
        {
            return windows.root().at(tree.indexOf(item));
        }
        return index(windowOf(parent), parent.indexOf(item));
    }

    private static int index(RowWindow window, int row)
    {
        return window != null ? window.at(row) : row;
    }

    /** The window of the rows of a group, {@code null} when they are not shown. */
    private RowWindow windowOf(TreeItem group)
    {
        int index = index(group);
        return index >= 0 && index < list.groups().size() ? windows.group(index) : null;
    }

    /** The place of a row, for a row that stands for the rest the place next to it; {@code null} for none. */
    private Position place(TreeItem item)
    {
        TreeItem parent = item.getParentItem();
        RowWindow window = parent != null ? windowOf(parent) : windows.root();
        int index = window != null ? window.neighbour(index(item)) : -1;
        if (parent == null && !flat())
        {
            return index >= 0 && index < list.groups().size() ? new Position(index, -1) : null;
        }
        int group = parent != null ? index(parent) : 0;
        if (parent != null && index < 0)
        {
            // The only row of a group without room.
            return at(group, 0) != null ? new Position(group, -1) : null;
        }
        return at(group, index) != null ? new Position(group, index) : null;
    }

    /** Whether the selected row that shows more is still there while the top row stays. */
    private boolean keepsMore(Position top)
    {
        if (selectedMore == null)
        {
            return false;
        }
        windows.reveal(top, null);
        int group = indexOfGroup(selectedMore.group());
        if (selectedMore.group() == null)
        {
            return windows.root().row(selectedMore.direction()) >= 0;
        }
        return group >= 0 && list.groups().get(group).expanded() && windows.root().contains(group)
            && windows.group(group) != null && windows.group(group).row(selectedMore.direction()) >= 0;
    }

    /** The selected row that shows more, after {@link #keepsMore}. */
    private TreeItem moreItem()
    {
        if (selectedMore.group() == null)
        {
            return tree.getItem(windows.root().row(selectedMore.direction()));
        }
        int group = indexOfGroup(selectedMore.group());
        return item(new Position(group, -1)).getItem(windows.group(group).row(selectedMore.direction()));
    }

    /** The text of a row that stands for the rest, {@code null} for another row. */
    private String moreText(TreeItem item)
    {
        TreeItem parent = item.getParentItem();
        RowWindow window = parent != null ? windowOf(parent) : windows.root();
        int index = index(item);
        return window != null && index < 0 ? window.text(index) : null;
    }

    /** The issue of a row, {@code null} for a group. */
    private MergedIssue issue(TreeItem item)
    {
        TreeItem parent = item.getParentItem();
        if (parent == null && !flat())
        {
            return null;
        }
        return at(parent != null ? index(parent) : 0, index(item));
    }

    private MergedIssue at(int group, int row)
    {
        boolean exists = group >= 0 && group < list.groups().size() && row >= 0
            && row < list.groups().get(group).issues().size();
        return exists ? list.at(new Position(group, row)) : null;
    }

    private IssueGroup group(TreeItem item)
    {
        int index = flat() || item.getParentItem() != null ? -1 : index(item);
        return index >= 0 && index < list.groups().size() ? list.groups().get(index) : null;
    }

    private void fill(Event event)
    {
        TreeItem item = (TreeItem)event.item;
        TreeItem parent = item.getParentItem();
        RowWindow window = parent != null ? windowOf(parent) : windows.root();
        int index = index(window, event.index);
        if (index < 0)
        {
            item.setText(MESSAGE, window.text(index));
            item.setData(null);
            return;
        }
        if (parent == null && !flat())
        {
            if (index < list.groups().size())
            {
                fillGroup(item, index);
            }
            return;
        }
        MergedIssue issue = at(parent != null ? index(parent) : 0, index);
        if (issue != null)
        {
            fillRow(item, texts.apply(issue));
        }
    }

    private void fillGroup(TreeItem item, int index)
    {
        IssueGroup group = list.groups().get(index);
        if (item.getItemCount() != rows(index))
        {
            item.setItemCount(rows(index));
        }
        // The whole title, for screen readers; paintGroup draws it.
        item.setText(MESSAGE, group.title());
        item.setFont(MESSAGE, Fonts.bold(tree));
        item.setBackground(palette.shade());
        if (list.grouping() == Grouping.SEVERITY)
        {
            severityOf(group).ifPresent(
                severity -> item.setImage(MESSAGE, icons.get(severity, palette.dark())));
        }
    }

    private static Optional<SeverityGroup> severityOf(IssueGroup group)
    {
        return group.issues().stream().findFirst().map(issue -> SeverityGroup.of(issue.issue().severity()));
    }

    private void fillRow(TreeItem item, RowTexts row)
    {
        GC gc = new GC(tree);
        gc.setFont(tree.getFont());
        for (int i = 0; i < columns.size(); i++)
        {
            Column column = columns.get(i);
            int room = plan.width(column) - (column == Column.MESSAGE ? ROW_INDENT : CELL_PADDING);
            switch (column)
            {
                case MESSAGE ->
                {
                    item.setImage(i, icons.get(row.severity(), palette.dark()));
                    item.setText(i, cut(row.message(), room, gc));
                }
                case MODULE -> item.setText(i, cut(row.module(), room, gc));
                case ORIGIN -> fillOrigin(item, i, row);
                case LINE -> item.setText(i, row.line());
                case RULE -> item.setText(i, cut(row.rule(), room, gc));
            }
        }
        gc.dispose();
        item.setData(Boolean.valueOf(row.origin() == OriginKind.LIVE || row.origin() == OriginKind.UNVERIFIED));
    }

    private void fillOrigin(TreeItem item, int index, RowTexts row)
    {
        if (plan.originAsIcon())
        {
            item.setImage(index, icons.get(row.origin(), palette.dark()));
        }
        else
        {
            item.setText(index, row.originName());
        }
        item.setFont(index, row.origin() == OriginKind.LIVE ? Fonts.bold(tree) : null);
    }

    private static String cut(String text, int width, GC gc)
    {
        return TextCut.cut(text, width, part -> gc.textExtent(part).x);
    }

    private int rowHeight(GC gc)
    {
        return gc.getFontMetrics().getHeight() + ROW_PADDING;
    }

    /**
     * The secondary columns are drawn here: GTK draws the text of a tree with a listener for its cells always in
     * black. So are the rows of the groups, whose texts go over several cells. The selected row keeps the colour of the
     * system.
     */
    private void erase(Event event)
    {
        if (event.index != MESSAGE || group((TreeItem)event.item) != null)
        {
            event.detail &= ~SWT.FOREGROUND;
        }
    }

    private void paint(Event event)
    {
        TreeItem item = (TreeItem)event.item;
        IssueGroup group = group(item);
        if (group != null)
        {
            paintGroup(event, item, group);
        }
        else if (event.index != MESSAGE)
        {
            paintSecondary(event, item);
        }
    }

    private void paintSecondary(Event event, TreeItem item)
    {
        paintImage(event, item);
        String text = item.getText(event.index);
        if (!text.isEmpty())
        {
            boolean live = columns.get(event.index) == Column.ORIGIN && Boolean.TRUE.equals(item.getData());
            event.gc.setFont(item.getFont(event.index));
            if ((event.detail & SWT.SELECTED) == 0)
            {
                event.gc.setForeground(live ? palette.sonar() : palette.dim());
            }
            event.gc.drawText(text, item.getTextBounds(event.index).x,
                event.y + (event.height - event.gc.getFontMetrics().getHeight()) / 2, true);
        }
    }

    private static void paintImage(Event event, TreeItem item)
    {
        Image image = item.getImage(event.index);
        if (image != null)
        {
            event.gc.drawImage(image, item.getImageBounds(event.index).x,
                event.y + (event.height - image.getBounds().height) / 2);
        }
    }

    /** Draws the part of the row of a group that is in one cell; SWT clips it to this cell on every system. */
    private void paintGroup(Event event, TreeItem item, IssueGroup group)
    {
        paintImage(event, item);
        GC gc = event.gc;
        Font bold = Fonts.bold(tree);
        Font plain = tree.getFont();
        GroupLine line = GroupLine.compute(group, item.getTextBounds(MESSAGE).x, left(columns.size()),
            text -> width(gc, bold, text), text -> width(gc, plain, text));
        for (GroupLine.Part part : line.touching(left(event.index), left(event.index + 1)))
        {
            boolean title = part.role() == GroupLine.Role.TITLE;
            gc.setFont(title ? bold : plain);
            if ((event.detail & SWT.SELECTED) == 0)
            {
                gc.setForeground(title ? palette.text() : palette.dim());
            }
            gc.drawText(part.text(), part.x(), event.y + (event.height - gc.getFontMetrics().getHeight()) / 2, true);
        }
    }

    private static int width(GC gc, Font font, String text)
    {
        gc.setFont(font);
        return gc.textExtent(text).x;
    }

    /** The left edge of a column, or the right edge of the last one. */
    private int left(int index)
    {
        return columns.subList(0, index).stream().mapToInt(plan::width).sum();
    }

    /**
     * Adapts only the widths while the user drags a border: creating and disposing columns writes to every row that
     * exists. The columns and the cut texts follow when the width has settled.
     */
    private void resized()
    {
        int width = tree.getClientArea().width;
        if (width <= 0)
        {
            return;
        }
        if (!tree.isVisible() || tree.getItemCount() == 0)
        {
            fitColumns();
            return;
        }
        ColumnPlan target = ColumnPlan.compute(width, list.grouping(), needs());
        if (!target.equals(plan))
        {
            boolean sameCells = target.columns().equals(columns) && target.originAsIcon() == plan.originAsIcon();
            applyColumns(sameCells ? target : plan.resized(width));
            // Rows filled meanwhile are cut for a passing width.
            filledPlan = null;
            tree.getDisplay().timerExec(RESIZE_PAUSE, resizeSettled);
        }
    }

    /** Only now the toolkit has placed the scroll bars. One change of the rows leads to one fit, so this ends. */
    private void fitAfterPaint()
    {
        if (fitWanted)
        {
            fitWanted = false;
            tree.getDisplay().asyncExec(this::fitColumns);
        }
    }

    private void fitColumns()
    {
        if (tree.isDisposed())
        {
            return;
        }
        tree.getDisplay().timerExec(-1, resizeSettled);
        int width = tree.getClientArea().width;
        if (width <= 0)
        {
            return;
        }
        ColumnPlan newPlan = ColumnPlan.compute(width, list.grouping(), needs());
        if (!newPlan.equals(plan))
        {
            applyColumns(newPlan);
        }
        if (!newPlan.equals(filledPlan))
        {
            filledPlan = newPlan;
            tree.clearAll(true);
        }
    }

    /** Leaves only the columns that are shown, see {@link ColumnPlan#columns()}. */
    private void applyColumns(ColumnPlan newPlan)
    {
        plan = newPlan;
        columns = plan.columns();
        while (tree.getColumnCount() > columns.size())
        {
            tree.getColumn(tree.getColumnCount() - 1).dispose();
        }
        while (tree.getColumnCount() < columns.size())
        {
            addColumn();
        }
        for (int i = 0; i < columns.size(); i++)
        {
            TreeColumn column = tree.getColumn(i);
            int width = plan.width(columns.get(i));
            if (column.getWidth() != width)
            {
                column.setWidth(width);
            }
        }
    }

    private void addColumn()
    {
        new TreeColumn(tree, SWT.LEFT).setResizable(false);
    }

    private ColumnPlan.Needs needs()
    {
        GC gc = new GC(tree);
        gc.setFont(Fonts.bold(tree));
        int origin = 0;
        for (String name : new String[] { IssuesMessages.Origin_Server, IssuesMessages.Origin_Live,
            IssuesMessages.Origin_Stale, IssuesMessages.Origin_Unverified, IssuesMessages.Origin_Check })
        {
            origin = Math.max(origin, gc.textExtent(name).x);
        }
        int line = gc.textExtent(IssuesMessages.format(IssuesMessages.Line_Number, "00000")).x; //$NON-NLS-1$
        gc.dispose();
        return new ColumnPlan.Needs(MODULE_COLUMN, origin + CELL_PADDING, ICON_COLUMN, line + CELL_PADDING,
            RULE_COLUMN);
    }

    /**
     * On macOS the tree also reports rows that were selected for a moment while {@link #show} replaced them, and the
     * event comes only after that. So it counts only when its row is still the selected one.
     */
    private void selectionReported(TreeItem item)
    {
        TreeItem[] selection = tree.getSelection();
        boolean withoutRow = item == null && selectedPosition != null && !windows.contains(selectedPosition);
        if (item == (selection.length > 0 ? selection[0] : null) && !withoutRow)
        {
            userSelected(item);
        }
    }

    private void userSelected(TreeItem item)
    {
        remember(item);
        if (selectedMore == null)
        {
            revision++;
        }
        handler.selected(selected);
    }

    private void remember(TreeItem item)
    {
        Position place = item != null ? place(item) : null;
        boolean inGroup = place != null && place.row() >= 0;
        selected = item != null ? issue(item) : null;
        selectedPosition = inGroup ? place : null;
        // The row of another issue says nothing about this one.
        knownGroup = null;
        rememberPlace();
        selectedGroup = place != null && !inGroup ? list.groups().get(place.group()).key() : null;
        TreeItem parent = item != null ? item.getParentItem() : null;
        IssueGroup group = parent != null ? group(parent) : null;
        selectedMore = item != null && moreText(item) != null
            ? new More(group != null ? group.key() : null, index(item)) : null;
    }

    /** Enter or a double click: opens an issue, folds or unfolds a group, shows more of the list. */
    private void activate(TreeItem item)
    {
        MergedIssue issue = item != null ? issue(item) : null;
        if (issue != null)
        {
            handler.opened(issue);
        }
        else if (item != null && group(item) != null)
        {
            boolean expanded = !item.getExpanded();
            setExpanded(item, index(item), expanded);
            expansionChanged(item, expanded);
        }
        else if (item != null && moreText(item) != null)
        {
            // The toolkit still works with the row while it reports the event.
            int asked = revision;
            tree.getDisplay().asyncExec(() ->
            {
                if (!tree.isDisposed() && revision == asked && !item.isDisposed() && moreText(item) != null)
                {
                    revision++;
                    showMore(item);
                }
            });
        }
    }

    /** The user unfolds a group; the toolkit does it after this event. */
    private void expanding(TreeItem item)
    {
        if (group(item) != null)
        {
            int index = index(item);
            windows.open(index);
            fillGroup(item, index);
            clearRows(item);
            expansionChanged(item, true);
        }
    }

    /** Folded groups keep no rows, otherwise they would take the room of the open ones. */
    private void dropFoldedRows()
    {
        if (!tree.isDisposed() && !windows.complete())
        {
            Map<Integer, RowWindow> open = windows.openGroups();
            windows.closeFolded(list);
            showChanges(windows.root(), open);
        }
    }

    private void expansionChanged(TreeItem item, boolean expanded)
    {
        IssueGroup group = group(item);
        if (group != null)
        {
            int index = index(item);
            list = list.withExpansion(index, expanded);
            fitWanted = true;
            handler.expansionChanged(group.key(), expanded);
            boolean moreInGroup = selectedMore != null && group.key().equals(selectedMore.group());
            if (!expanded && (moreInGroup || selectedPosition != null && selectedPosition.group() == index))
            {
                // A hidden row must not stay selected.
                tree.setSelection(item);
                userSelected(item);
            }
            if (!expanded && !windows.complete())
            {
                // The toolkit still works with the rows while it reports the event.
                tree.getDisplay().asyncExec(this::dropFoldedRows);
            }
        }
    }

    private void showHint(String hint)
    {
        if (!Objects.equals(hint, tree.getToolTipText()))
        {
            tree.setToolTipText(hint);
        }
    }

    /** The explanation of the cell under the mouse. */
    String hint(Point point)
    {
        TreeItem item = tree.getItem(point);
        if (item == null)
        {
            return null;
        }
        String more = moreText(item);
        if (more != null)
        {
            return escaped(more + '\n' + IssuesMessages.List_MoreHint);
        }
        IssueGroup group = group(item);
        MergedIssue issue = group == null ? issue(item) : null;
        if (issue == null)
        {
            return group != null && !group.tooltip().isEmpty() ? escaped(group.title() + '\n' + group.tooltip())
                : null;
        }
        RowTexts row = texts.apply(issue);
        int index = columns.size() - 1;
        while (index > MESSAGE && !item.getBounds(index).contains(point))
        {
            index--;
        }
        return escaped(switch (columns.get(index))
        {
            case MESSAGE -> row.severityName() + ": " + row.message() + '\n' + row.module() + '\n' //$NON-NLS-1$
                + row.path();
            case MODULE -> row.module() + '\n' + row.path();
            case ORIGIN -> row.originHint();
            case LINE -> row.lineHint();
            case RULE -> row.ruleHint();
        });
    }

    private static String escaped(String text)
    {
        return text.isBlank() ? null : text.strip().replace("&", "&&"); //$NON-NLS-1$ //$NON-NLS-2$
    }
}
