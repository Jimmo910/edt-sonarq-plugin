/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeColumn;
import org.eclipse.swt.widgets.TreeItem;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.ui.issues.ColumnPlan;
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

    private static final int COLUMN_MESSAGE = 0;

    private static final int COLUMN_MODULE = 1;

    private static final int COLUMN_ORIGIN = 2;

    private static final int COLUMN_LINE = 3;

    private static final int COLUMN_RULE = 4;

    private static final int CELL_PADDING = 18;

    private static final int ICON_COLUMN = 32;

    private static final int MODULE_COLUMN = 260;

    private static final int RULE_COLUMN = 210;

    /** The expander, the icon and the gaps before the message of a row. */
    private static final int ROW_INDENT = 66;

    private static final int GROUP_INDENT = 42;

    private static final int COUNT_GAP = 8;

    private static final int ROW_PADDING = 7;

    private final Tree tree;

    private final IssueIcons icons;

    private final Handler handler;

    private final Function<MergedIssue, RowTexts> texts;

    private IssueList list = IssueList.EMPTY;

    private ColumnPlan columns;

    private Palette palette;

    private MergedIssue selected;

    private Position selectedPosition;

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
        for (int i = COLUMN_MESSAGE; i <= COLUMN_RULE; i++)
        {
            new TreeColumn(tree, SWT.LEFT).setResizable(false);
        }
        palette = Palette.of(tree);
        applyColumns(ColumnPlan.compute(INITIAL_WIDTH, Grouping.MODULE, needs()));
        tree.addListener(SWT.SetData, this::fill);
        tree.addListener(SWT.MeasureItem, event -> event.height = Math.max(event.height, rowHeight(event.gc)));
        tree.addListener(SWT.EraseItem, IssueTable::erase);
        tree.addListener(SWT.PaintItem, this::paint);
        tree.addListener(SWT.Resize, _ -> fitColumns());
        tree.addListener(SWT.Selection, event -> userSelected((TreeItem)event.item));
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
        return list.grouping() == Grouping.NONE;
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
                root.setItemCount(group.issues().size());
                root.setExpanded(group.expanded());
            }
        }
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
            position = list.nearest(selectedPosition);
        }
        if (position.isEmpty() && !list.groups().isEmpty() && list.groups().getFirst().expanded())
        {
            position = Optional.of(new Position(0, 0));
        }
        MergedIssue before = selected;
        selected = position.map(list::at).orElse(null);
        selectedPosition = position.orElse(null);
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
            group.setItemCount(list.groups().get(position.group()).issues().size());
            group.setExpanded(true);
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
        GC gc = new GC(tree);
        gc.setFont(Fonts.bold(tree));
        int room = columns.message() - GROUP_INDENT - COUNT_GAP
            - gc.textExtent(String.valueOf(group.issues().size())).x;
        String detail = detail(group, room, gc.textExtent(group.title()).x, gc);
        if (!detail.isEmpty())
        {
            room -= gc.textExtent(detail).x + COUNT_GAP;
        }
        item.setText(COLUMN_MESSAGE, TextCut.cut(group.title(), room, text -> gc.textExtent(text).x));
        gc.dispose();
        item.setData(detail);
        item.setFont(COLUMN_MESSAGE, Fonts.bold(tree));
        item.setBackground(palette.shade());
        if (list.grouping() == Grouping.SEVERITY)
        {
            severityOf(group).ifPresent(
                severity -> item.setImage(COLUMN_MESSAGE, icons.get(severity, palette.dark())));
        }
    }

    /** The rule key gets the room the title leaves, but at least a half of all. */
    private static String detail(IssueGroup group, int room, int title, GC gc)
    {
        return TextCut.cut(group.detail(), Math.max(room / 2, room - title) - COUNT_GAP,
            text -> gc.textExtent(text).x);
    }

    private static Optional<SeverityGroup> severityOf(IssueGroup group)
    {
        return group.issues().stream().findFirst().map(issue -> SeverityGroup.of(issue.issue().severity()));
    }

    private void fillRow(TreeItem item, RowTexts row)
    {
        GC gc = new GC(tree);
        gc.setFont(tree.getFont());
        item.setImage(COLUMN_MESSAGE, icons.get(row.severity(), palette.dark()));
        item.setText(COLUMN_MESSAGE,
            TextCut.cut(row.message(), columns.message() - ROW_INDENT, text -> gc.textExtent(text).x));
        if (columns.module() > 0)
        {
            item.setText(COLUMN_MODULE,
                TextCut.cut(row.module(), columns.module() - CELL_PADDING, text -> gc.textExtent(text).x));
        }
        if (columns.originAsIcon())
        {
            item.setImage(COLUMN_ORIGIN, icons.get(row.origin(), palette.dark()));
        }
        else
        {
            item.setText(COLUMN_ORIGIN, row.originName());
        }
        item.setText(COLUMN_LINE, row.line());
        if (columns.rule() > 0)
        {
            item.setText(COLUMN_RULE,
                TextCut.cut(row.rule(), columns.rule() - CELL_PADDING, text -> gc.textExtent(text).x));
        }
        gc.dispose();
        item.setFont(COLUMN_ORIGIN, row.origin() == OriginKind.LIVE ? Fonts.bold(tree) : null);
        item.setData(Boolean.valueOf(row.origin() == OriginKind.LIVE || row.origin() == OriginKind.UNVERIFIED));
    }

    private int rowHeight(GC gc)
    {
        return gc.getFontMetrics().getHeight() + ROW_PADDING;
    }

    /**
     * The secondary columns are drawn here: GTK draws the text of a tree with a listener for its cells always in
     * black. The selected row keeps the colour of the system.
     */
    private static void erase(Event event)
    {
        if (event.index != COLUMN_MESSAGE)
        {
            event.detail &= ~SWT.FOREGROUND;
        }
    }

    private void paint(Event event)
    {
        TreeItem item = (TreeItem)event.item;
        if (event.index == COLUMN_MESSAGE)
        {
            IssueGroup group = group(item);
            if (group != null)
            {
                paintAfterTitle(event, item, group);
            }
        }
        else
        {
            paintSecondary(event, item);
        }
    }

    private void paintSecondary(Event event, TreeItem item)
    {
        Image image = item.getImage(event.index);
        if (image != null)
        {
            Rectangle size = image.getBounds();
            event.gc.drawImage(image, item.getImageBounds(event.index).x,
                event.y + (event.height - size.height) / 2);
        }
        String text = item.getText(event.index);
        if (!text.isEmpty())
        {
            boolean live = event.index == COLUMN_ORIGIN && Boolean.TRUE.equals(item.getData());
            event.gc.setFont(item.getFont(event.index));
            if ((event.detail & SWT.SELECTED) == 0)
            {
                event.gc.setForeground(live ? palette.sonar() : palette.dim());
            }
            event.gc.drawText(text, item.getTextBounds(event.index).x,
                event.y + (event.height - event.gc.getFontMetrics().getHeight()) / 2, true);
        }
    }

    /** Writes the rule key and the number of rows after the title of a group. */
    private void paintAfterTitle(Event event, TreeItem item, IssueGroup group)
    {
        GC gc = event.gc;
        if ((event.detail & SWT.SELECTED) == 0)
        {
            gc.setForeground(palette.dim());
        }
        gc.setFont(Fonts.bold(tree));
        int x = item.getTextBounds(COLUMN_MESSAGE).x + gc.textExtent(item.getText(COLUMN_MESSAGE)).x + COUNT_GAP;
        gc.setFont(tree.getFont());
        int y = event.y + (event.height - gc.getFontMetrics().getHeight()) / 2;
        if (item.getData() instanceof String detail && !detail.isEmpty())
        {
            gc.drawText(detail, x, y, true);
            x += gc.textExtent(detail).x + COUNT_GAP;
        }
        gc.drawText(String.valueOf(group.issues().size()), x, y, true);
    }

    private void fitColumns()
    {
        int width = tree.getClientArea().width;
        if (width <= 0)
        {
            return;
        }
        ColumnPlan plan = ColumnPlan.compute(width, list.grouping(), needs());
        if (!plan.equals(columns))
        {
            applyColumns(plan);
            tree.clearAll(true);
        }
    }

    private void applyColumns(ColumnPlan plan)
    {
        columns = plan;
        int[] widths = { plan.message(), plan.module(), plan.origin(), plan.line(), plan.rule() };
        for (int i = 0; i < widths.length; i++)
        {
            tree.getColumn(i).setWidth(widths[i]);
        }
    }

    private ColumnPlan.Needs needs()
    {
        GC gc = new GC(tree);
        gc.setFont(Fonts.bold(tree));
        int origin = 0;
        for (String name : new String[] { IssuesMessages.Origin_Server, IssuesMessages.Origin_Live,
            IssuesMessages.Origin_Stale, IssuesMessages.Origin_Unverified })
        {
            origin = Math.max(origin, gc.textExtent(name).x);
        }
        int line = gc.textExtent(IssuesMessages.format(IssuesMessages.Line_Number, "00000")).x; //$NON-NLS-1$
        gc.dispose();
        return new ColumnPlan.Needs(MODULE_COLUMN, origin + CELL_PADDING, ICON_COLUMN, line + CELL_PADDING,
            RULE_COLUMN);
    }

    private void userSelected(TreeItem item)
    {
        selected = item != null ? issue(item) : null;
        selectedPosition = list.find(selected != null ? IssueKey.of(selected) : null).orElse(null);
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
            item.setExpanded(expanded);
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
        for (int column = COLUMN_MODULE; column <= COLUMN_RULE; column++)
        {
            if (item.getBounds(column).contains(point))
            {
                return escaped(switch (column)
                {
                    case COLUMN_MODULE -> row.module() + '\n' + row.path();
                    case COLUMN_ORIGIN -> row.originHint();
                    case COLUMN_LINE -> row.lineHint();
                    default -> row.ruleHint();
                });
            }
        }
        return escaped(row.severityName() + ": " + row.message() + '\n' + row.module() + '\n' //$NON-NLS-1$
            + row.path());
    }

    private static String escaped(String text)
    {
        return text.isBlank() ? null : text.strip().replace("&", "&&"); //$NON-NLS-1$ //$NON-NLS-2$
    }
}
