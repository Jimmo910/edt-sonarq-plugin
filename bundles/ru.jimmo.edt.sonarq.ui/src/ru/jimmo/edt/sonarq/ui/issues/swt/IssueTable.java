/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.List;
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
import ru.jimmo.edt.sonarq.ui.issues.OriginKind;
import ru.jimmo.edt.sonarq.ui.issues.RowTexts;
import ru.jimmo.edt.sonarq.ui.issues.SeverityGroup;
import ru.jimmo.edt.sonarq.ui.issues.TextCut;

/**
 * The list of issues: a virtual tree that asks for the texts of a row when the row becomes visible. The
 * selection, the expanded groups and the scroll position survive an update of the data.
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

    /** Above this number of rows only the expanded groups get their rows at once. */
    private static final int EAGER_LIMIT = 2000;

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

    private Position selectedPosition;

    /** The key of the group and the row the selected issue had while its place in the code was known. */
    private String knownGroup;

    private int knownRow;

    /** The key of the selected group, {@code null} when an issue or nothing is selected. */
    private String selectedGroup;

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
        tree.addListener(SWT.Expand, event -> expansionChanged((TreeItem)event.item, true));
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
            reselect(change);
            scrollTo(top);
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
        if (flat())
        {
            tree.setItemCount(list.shown());
            return;
        }
        tree.setItemCount(list.groups().size());
        boolean eager = list.shown() <= EAGER_LIMIT;
        for (int i = 0; i < list.groups().size(); i++)
        {
            IssueGroup group = list.groups().get(i);
            if (eager || group.expanded())
            {
                // Asking the tree for all its roots would create every one of them.
                TreeItem root = tree.getItem(i);
                if (group.expanded())
                {
                    setExpanded(root, i, true);
                }
                else
                {
                    root.setItemCount(group.issues().size());
                }
            }
        }
    }

    /**
     * Folds or unfolds a group. Its texts are set before: on macOS setExpanded marks the row of a virtual tree as
     * filled, and the tree never asks for its texts afterwards.
     */
    private void setExpanded(TreeItem item, int group, boolean expanded)
    {
        fillGroup(item, list.groups().get(group));
        item.setExpanded(expanded);
    }

    private void reselect(Change change)
    {
        if (change == Change.DATA && selected == null && reselectGroup())
        {
            return;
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
        MergedIssue before = selected;
        selected = position.map(list::at).orElse(null);
        selectedPosition = position.orElse(null);
        rememberPlace();
        selectedGroup = null;
        if (position.isPresent())
        {
            expand(position.get());
            tree.setSelection(item(position.get()));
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

    private boolean reselectGroup()
    {
        int group = indexOfGroup(selectedGroup);
        if (group >= 0)
        {
            tree.setSelection(tree.getItem(group));
        }
        return group >= 0;
    }

    /** Makes the row at a position visible. */
    private void expand(Position position)
    {
        if (!flat() && !list.groups().get(position.group()).expanded())
        {
            TreeItem group = tree.getItem(position.group());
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
        expand(position.get());
        TreeItem item = item(position.get());
        tree.setSelection(item);
        tree.showItem(item);
        userSelected(item);
        return true;
    }

    private TreeItem item(Position position)
    {
        return flat() ? tree.getItem(position.row()) : tree.getItem(position.group()).getItem(position.row());
    }

    /** What a row shows, in a form that can be found again after the data changed. */
    private Object identity(TreeItem item)
    {
        if (item == null || item.isDisposed())
        {
            return null;
        }
        MergedIssue issue = issue(item);
        if (issue != null)
        {
            return IssueKey.of(issue);
        }
        IssueGroup group = group(item);
        return group != null ? group.key() : null;
    }

    private void scrollTo(Object identity)
    {
        if (identity instanceof IssueKey key)
        {
            list.find(key).filter(position -> flat() || list.groups().get(position.group()).expanded())
                .ifPresent(position -> tree.setTopItem(item(position)));
        }
        else if (indexOfGroup(identity) >= 0)
        {
            tree.setTopItem(tree.getItem(indexOfGroup(identity)));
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
        if (flat())
        {
            return position.row() + 1;
        }
        int rows = position.group() + 1;
        for (IssueGroup group : list.groups().subList(0, position.group()))
        {
            rows += group.expanded() ? group.issues().size() : 0;
        }
        return rows + position.row() + 1;
    }

    /** The issue of a row, {@code null} for a group. */
    private MergedIssue issue(TreeItem item)
    {
        TreeItem parent = item.getParentItem();
        if (parent == null && !flat())
        {
            return null;
        }
        int group = parent != null ? tree.indexOf(parent) : 0;
        int row = parent != null ? parent.indexOf(item) : tree.indexOf(item);
        return at(group, row);
    }

    private MergedIssue at(int group, int row)
    {
        boolean exists = group >= 0 && group < list.groups().size() && row >= 0
            && row < list.groups().get(group).issues().size();
        return exists ? list.at(new Position(group, row)) : null;
    }

    private IssueGroup group(TreeItem item)
    {
        int index = flat() || item.getParentItem() != null ? -1 : tree.indexOf(item);
        return index >= 0 && index < list.groups().size() ? list.groups().get(index) : null;
    }

    private void fill(Event event)
    {
        TreeItem item = (TreeItem)event.item;
        TreeItem parent = item.getParentItem();
        if (parent == null && !flat())
        {
            if (event.index < list.groups().size())
            {
                fillGroup(item, list.groups().get(event.index));
            }
            return;
        }
        MergedIssue issue = at(parent != null ? tree.indexOf(parent) : 0, event.index);
        if (issue != null)
        {
            fillRow(item, texts.apply(issue));
        }
    }

    private void fillGroup(TreeItem item, IssueGroup group)
    {
        if (item.getItemCount() != group.issues().size())
        {
            item.setItemCount(group.issues().size());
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
        if (event.index != MESSAGE || !flat() && ((TreeItem)event.item).getParentItem() == null)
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
        if (item == (selection.length > 0 ? selection[0] : null))
        {
            userSelected(item);
        }
    }

    private void userSelected(TreeItem item)
    {
        selected = item != null ? issue(item) : null;
        selectedPosition = list.find(selected != null ? IssueKey.of(selected) : null).orElse(null);
        // The row of another issue says nothing about this one.
        knownGroup = null;
        rememberPlace();
        IssueGroup group = item != null ? group(item) : null;
        selectedGroup = group != null ? group.key() : null;
        handler.selected(selected);
    }

    /** Enter or a double click: opens an issue, folds or unfolds a group. */
    private void activate(TreeItem item)
    {
        MergedIssue issue = item != null ? issue(item) : null;
        if (issue != null)
        {
            handler.opened(issue);
        }
        else if (item != null)
        {
            boolean expanded = !item.getExpanded();
            setExpanded(item, tree.indexOf(item), expanded);
            expansionChanged(item, expanded);
        }
    }

    private void expansionChanged(TreeItem item, boolean expanded)
    {
        IssueGroup group = group(item);
        if (group != null)
        {
            int index = tree.indexOf(item);
            list = list.withExpansion(index, expanded);
            fitWanted = true;
            handler.expansionChanged(group.key(), expanded);
            if (!expanded && selectedPosition != null && selectedPosition.group() == index)
            {
                // A hidden row must not stay selected.
                tree.setSelection(item);
                userSelected(item);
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
