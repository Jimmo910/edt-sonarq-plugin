/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Layout;
import org.eclipse.swt.widgets.Text;

import ru.jimmo.edt.sonarq.ui.issues.ChipModel;
import ru.jimmo.edt.sonarq.ui.issues.FilterPlan;
import ru.jimmo.edt.sonarq.ui.issues.FilterPlan.ChipForm;
import ru.jimmo.edt.sonarq.ui.issues.Grouping;
import ru.jimmo.edt.sonarq.ui.issues.IssuesMessages;
import ru.jimmo.edt.sonarq.ui.issues.IssuesTab;
import ru.jimmo.edt.sonarq.ui.issues.SeverityGroup;
import ru.jimmo.edt.sonarq.ui.issues.TabModel;
import ru.jimmo.edt.sonarq.ui.issues.ViewModel;

/** The tabs, the search, the severity switches and the grouping, in one or two lines. */
final class FilterBar extends Composite
{
    /** Receives what the user changes. */
    interface Handler
    {
        void tabChosen(IssuesTab tab);

        void searchChanged(String text);

        void severityToggled(SeverityGroup severity);

        void groupingChosen(Grouping grouping);

        void detailsToggled();

        /** The user pressed the arrow down in the search field. */
        void listWanted();
    }

    private static final int MARGIN = 10;

    private static final int GAP = 8;

    private static final int VERTICAL = 5;

    private static final int TAB_RADIUS = 9;

    /** The search waits until the user stops typing. */
    private static final int SEARCH_DELAY = 200;

    private final Handler handler;

    private final Composite tabStrip;

    private final Map<IssuesTab, FlatButton> tabs = new EnumMap<>(IssuesTab.class);

    private final Text search;

    private final Map<SeverityGroup, FlatButton> chips = new EnumMap<>(SeverityGroup.class);

    private final FlatButton groupings;

    private final FlatButton details;

    private final Runnable searchLater;

    private Grouping grouping = Grouping.MODULE;

    /** Whether the text of the field is being set by the program. */
    private boolean updating;

    /**
     * @param parent the parent, not {@code null}
     * @param icons the icons, not {@code null}
     * @param handler receives what the user changes, not {@code null}
     */
    FilterBar(Composite parent, IssueIcons icons, Handler handler)
    {
        super(parent, SWT.NONE);
        this.handler = handler;
        tabStrip = new Composite(this, SWT.NONE);
        tabStrip.addListener(SWT.Paint, event ->
        {
            Point size = tabStrip.getSize();
            event.gc.setAntialias(SWT.ON);
            event.gc.setBackground(Palette.of(this).frame());
            event.gc.fillRoundRectangle(0, 0, size.x, size.y, TAB_RADIUS, TAB_RADIUS);
        });
        for (IssuesTab tab : IssuesTab.values())
        {
            FlatButton button = new FlatButton(tabStrip, FlatButton.Kind.TAB, icons);
            button.onPress(() -> handler.tabChosen(tab));
            tabs.put(tab, button);
        }
        search = createSearch();
        searchLater = () ->
        {
            if (!isDisposed())
            {
                handler.searchChanged(search.getText());
            }
        };
        for (SeverityGroup severity : SeverityGroup.values())
        {
            FlatButton chip = new FlatButton(this, FlatButton.Kind.SWITCH, icons);
            chip.setIcon(IssueIcons.name(severity));
            chip.onPress(() -> handler.severityToggled(severity));
            chips.put(severity, chip);
        }
        groupings = new FlatButton(this, FlatButton.Kind.SELECTOR, icons);
        groupings.setIcon(IssueIcons.GROUP);
        groupings.onPress(this::dropGroupings);
        details = new FlatButton(this, FlatButton.Kind.PUSH, icons);
        details.setIcon(IssueIcons.DETAILS);
        details.setShortForm(true);
        details.setTexts(IssuesMessages.Details_Show, ""); //$NON-NLS-1$
        details.setToolTipText(IssuesMessages.Details_Show);
        details.onPress(handler::detailsToggled);
        details.setVisible(false);
        setLayout(new Lines());
    }

    private Text createSearch()
    {
        Text field = new Text(this, SWT.SEARCH | SWT.ICON_SEARCH | SWT.ICON_CANCEL);
        field.setMessage(IssuesMessages.Search_Hint);
        field.setToolTipText(IssuesMessages.Search_Tooltip);
        field.addListener(SWT.Modify, _ ->
        {
            if (!updating)
            {
                getDisplay().timerExec(SEARCH_DELAY, searchLater);
            }
        });
        field.addListener(SWT.DefaultSelection, event ->
        {
            // The cross only tells that it was pressed, the text is left to its owner.
            if (event.detail == SWT.ICON_CANCEL)
            {
                getDisplay().timerExec(-1, searchLater);
                clearSearch();
                handler.searchChanged(""); //$NON-NLS-1$
            }
        });
        field.addListener(SWT.KeyDown, event ->
        {
            if (event.keyCode == SWT.ARROW_DOWN)
            {
                handler.listWanted();
            }
            else if (event.keyCode == SWT.ESC && !field.getText().isEmpty())
            {
                field.setText(""); //$NON-NLS-1$
                event.doit = false;
            }
        });
        return field;
    }

    /**
     * @param model what to show, not {@code null}
     * @param searchText the search text, not {@code null}
     * @param newGrouping the grouping, not {@code null}
     */
    void show(ViewModel model, String searchText, Grouping newGrouping)
    {
        for (TabModel tab : model.tabs())
        {
            FlatButton button = tabs.get(tab.tab());
            button.setTexts(tab.label(), tab.shortLabel());
            button.setAccessibleName(tab.label());
            button.setToolTipText(tab.title());
            button.setChosen(tab.selected());
        }
        for (ChipModel chip : model.chips())
        {
            FlatButton button = chips.get(chip.severity());
            String title = chip.severity().title();
            button.setTexts(title + ' ' + chip.count(), String.valueOf(chip.count()));
            button.setAccessibleName(title + ' ' + chip.count());
            button.setChosen(chip.enabled());
            button.setToolTipText(IssuesMessages.format(
                chip.enabled() ? IssuesMessages.Severity_Hide : IssuesMessages.Severity_Show,
                title + ' ' + chip.count()));
        }
        grouping = newGrouping;
        groupings.setTexts(title(grouping), ""); //$NON-NLS-1$
        groupings.setAccessibleName(IssuesMessages.Grouping_Label + ": " + title(grouping)); //$NON-NLS-1$
        groupings.setToolTipText(IssuesMessages.Grouping_Label + ": " + title(grouping)); //$NON-NLS-1$
        if (!searchText.equals(search.getText()) && !search.isFocusControl())
        {
            updating = true;
            search.setText(searchText);
            updating = false;
        }
        layout(true);
    }

    void apply(Palette palette)
    {
        tabStrip.setBackground(palette.bar());
        tabStrip.setForeground(palette.text());
    }

    /** Empties the search field without a notification. */
    void clearSearch()
    {
        updating = true;
        search.setText(""); //$NON-NLS-1$
        updating = false;
    }

    /**
     * @param offered whether the button of the details is shown, because there is no room for the pane
     */
    void offerDetails(boolean offered)
    {
        if (details.getVisible() != offered)
        {
            details.setVisible(offered);
            layout(true);
        }
    }

    /** Opens or closes the details, as a click on their button does. */
    void pressDetails()
    {
        details.press();
    }

    void enableDetails(boolean enabled)
    {
        details.setEnabled(enabled);
    }

    void focusSearch()
    {
        search.setFocus();
        search.selectAll();
    }

    private static String title(Grouping grouping)
    {
        return switch (grouping)
        {
            case MODULE -> IssuesMessages.Grouping_Module;
            case RULE -> IssuesMessages.Grouping_Rule;
            case SEVERITY -> IssuesMessages.Grouping_Severity;
            case NONE -> IssuesMessages.Grouping_None;
        };
    }

    private void dropGroupings()
    {
        Menus.drop(groupings, List.of(Grouping.values()), FilterBar::title, choice -> choice == grouping,
            handler::groupingChosen);
    }

    /** Places the parts as {@link FilterPlan} decides. */
    private final class Lines extends Layout
    {
        @Override
        protected Point computeSize(Composite composite, int widthHint, int heightHint, boolean flushCache)
        {
            int width = widthHint != SWT.DEFAULT ? widthHint : composite.getSize().x;
            return new Point(width, plan(width - 2 * MARGIN).lines() * (lineHeight() + VERTICAL) + VERTICAL);
        }

        private int lineHeight()
        {
            return Math.max(groupings.height() + 2, search.computeSize(SWT.DEFAULT, SWT.DEFAULT).y);
        }

        private FilterPlan plan(int width)
        {
            return FilterPlan.compute(width,
                new FilterPlan.Needs(tabsWidth(false) + GAP, right(ChipForm.NAMES), right(ChipForm.COUNTS)));
        }

        private int tabsWidth(boolean brief)
        {
            return tabs.values().stream().mapToInt(tab -> tab.widthOf(brief) + 1).sum() + 1;
        }

        /** The controls on the right, each with a gap before it. */
        private List<FlatButton> rightControls()
        {
            List<FlatButton> controls = new ArrayList<>(chips.values());
            controls.add(groupings);
            if (details.getVisible())
            {
                controls.add(details);
            }
            return controls;
        }

        private int right(ChipForm form)
        {
            return rightControls().stream().mapToInt(control -> widthOf(control, form) + GAP).sum();
        }

        private int widthOf(FlatButton control, ChipForm form)
        {
            return form == ChipForm.ICONS && chips.containsValue(control) ? control.iconWidth()
                : control.widthOf(form != ChipForm.NAMES || control == details);
        }

        @Override
        protected void layout(Composite composite, boolean flushCache)
        {
            Rectangle area = composite.getClientArea();
            int width = area.width - 2 * MARGIN;
            FilterPlan plan = plan(width);
            int height = lineHeight();
            placeTabs(plan.shortTabs(), width, height);
            int next = height + VERTICAL;
            int second = plan.lines() > 1 ? VERTICAL + next : VERTICAL;
            int last = plan.lines() > 2 ? second + next : second;
            int searchLeft = plan.lines() > 1 ? MARGIN : MARGIN + tabStrip.getSize().x + GAP;
            place(search, searchLeft, second, plan.search(), height);
            int x = area.width - MARGIN;
            for (FlatButton control : rightControls().reversed())
            {
                control.setShortForm(plan.chips() != ChipForm.NAMES || control == details);
                control.setIconOnly(plan.chips() == ChipForm.ICONS && chips.containsValue(control));
                int needed = widthOf(control, plan.chips());
                x -= needed;
                control.setBounds(x, last + (height - control.height()) / 2, needed, control.height());
                x -= GAP;
            }
        }

        private void place(Control control, int x, int y, int width, int height)
        {
            int needed = Math.min(height, control.computeSize(SWT.DEFAULT, SWT.DEFAULT).y);
            control.setBounds(x, y + (height - needed) / 2, width, needed);
        }

        private void placeTabs(boolean brief, int width, int height)
        {
            int tabHeight = Math.min(height, groupings.height() + 2);
            tabStrip.setBounds(MARGIN, VERTICAL + (height - tabHeight) / 2, Math.min(width, tabsWidth(brief)),
                tabHeight);
            int x = 1;
            for (FlatButton tab : tabs.values())
            {
                tab.setShortForm(brief);
                int needed = tab.widthOf(brief);
                tab.setBounds(x, 1, needed, tabHeight - 2);
                x += needed + 1;
            }
        }
    }
}
