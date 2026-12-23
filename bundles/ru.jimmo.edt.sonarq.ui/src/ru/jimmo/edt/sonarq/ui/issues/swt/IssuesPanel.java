/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.DND;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Layout;
import org.eclipse.swt.widgets.Menu;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.ui.issues.Grouping;
import ru.jimmo.edt.sonarq.ui.issues.IssueKey;
import ru.jimmo.edt.sonarq.ui.issues.IssuesActions;
import ru.jimmo.edt.sonarq.ui.issues.IssuesActions.Failure;
import ru.jimmo.edt.sonarq.ui.issues.IssuesPresenter;
import ru.jimmo.edt.sonarq.ui.issues.IssuesTab;
import ru.jimmo.edt.sonarq.ui.issues.SeverityGroup;
import ru.jimmo.edt.sonarq.ui.issues.UserCommand;
import ru.jimmo.edt.sonarq.ui.issues.ViewChoices;
import ru.jimmo.edt.sonarq.ui.issues.ViewInput;
import ru.jimmo.edt.sonarq.ui.issues.ViewModel;

/**
 * The issues view without the workbench: draws what {@link IssuesPresenter} decides and passes the actions of the
 * user to {@link IssuesActions}. All methods have to be called on the UI thread.
 *
 * <p>In a wide panel the details are on the right; in a narrow one they replace the list on request.
 */
public final class IssuesPanel extends Composite
{
    /** The panel is wide enough for the list and the details side by side. */
    private static final int WIDE = 900;

    private static final int[] WEIGHTS = { 70, 30 };

    private final IssuesPresenter presenter;

    private final IssuesActions actions;

    private final HeaderBar header;

    private final BannerBar banner;

    private final FilterBar filter;

    private final Composite body;

    private final StackLayout bodyStack = new StackLayout();

    private final SashForm sash;

    private final IssueTable table;

    private final DetailsPane details;

    private final PagePane page;

    private final Composite statusBar;

    private final CutLabel status;

    private ViewInput input = ViewInput.of(null);

    private ViewChoices choices = ViewChoices.DEFAULT;

    private ViewModel model;

    /** The rules the list was built with. */
    private Object rules;

    private Consumer<ViewChoices> choicesListener = _ ->
    {
        // Nobody keeps them yet.
    };

    private Palette palette;

    private boolean wide = true;

    /** Whether the details replace the list in a narrow panel. */
    private boolean detailsOpen;

    /**
     * @param parent the parent, not {@code null}
     * @param presenter decides what to show, not {@code null}
     * @param actions receives the actions of the user, not {@code null}
     */
    public IssuesPanel(Composite parent, IssuesPresenter presenter, IssuesActions actions)
    {
        super(parent, SWT.NONE);
        this.presenter = presenter;
        this.actions = actions;
        IssueIcons icons = new IssueIcons(this);
        header = new HeaderBar(this, icons, actions);
        banner = new BannerBar(this, icons, this::run);
        filter = new FilterBar(this, icons, new FilterHandler());
        body = new Composite(this, SWT.NONE);
        body.setLayout(bodyStack);
        sash = new SashForm(body, SWT.HORIZONTAL | SWT.SMOOTH);
        sash.setSashWidth(5);
        table = new IssueTable(sash, icons, issue -> presenter.row(issue, input), new TableHandler());
        details = new DetailsPane(sash, icons, this::run);
        sash.setWeights(WEIGHTS);
        page = new PagePane(body, icons, this::run);
        statusBar = new Composite(this, SWT.NONE);
        status = new CutLabel(statusBar);
        statusBar.setLayout(new StatusLine());
        setLayout(new Rows());
        applyPalette(Palette.of(table.control()));
        // A theme is applied after the widgets are created and may change later.
        addListener(SWT.Paint, _ -> checkTheme());
        table.control().addListener(SWT.Paint, _ -> checkTheme());
        addListener(SWT.Resize, _ -> fitDetails());
        for (Control control : new Control[] { header, filter, body })
        {
            listenForFind(control);
        }
        render(IssueTable.Change.VIEW);
    }

    /**
     * Shows new data. The selection, the expanded groups and the scroll position stay.
     *
     * @param newInput the data, not {@code null}
     */
    public void setInput(ViewInput newInput)
    {
        checkWidget();
        boolean otherProject = input.project() != null && !input.project().equals(newInput.project());
        boolean onlyProgress = isOnlyProgress(input, newInput) && presenter.rulesRevision() == rules;
        input = newInput;
        if (onlyProgress)
        {
            showProgress();
            return;
        }
        render(otherProject ? IssueTable.Change.VIEW : IssueTable.Change.DATA);
    }

    /** Tells whether a running refresh went on and nothing else changed. */
    private static boolean isOnlyProgress(ViewInput before, ViewInput now)
    {
        return before.progress() != null && now.progress() != null && !now.progress().equals(before.progress())
            && now.snapshot() == before.snapshot() && now.withProgress(before.progress()).equals(before);
    }

    /** Leaves the list alone: the progress changes every second for many minutes. */
    private void showProgress()
    {
        model = presenter.withProgress(model, input);
        header.show(model.header(), input);
        if (model.page() != null)
        {
            page.show(model.page());
        }
    }

    /**
     * @return the tab, the filter and the grouping, to be kept between sessions, never {@code null}
     */
    public ViewChoices getChoices()
    {
        checkWidget();
        return choices;
    }

    /**
     * @param newChoices the tab, the filter and the grouping, not {@code null}
     */
    public void setChoices(ViewChoices newChoices)
    {
        checkWidget();
        choose(newChoices);
    }

    /**
     * Selects an issue, for "Show in the list". Opens the whole project and clears the filter when the current list
     * does not contain it. Details that cover the list are closed, so that {@link #setFocus()} goes to the issue.
     *
     * @param key the key of the issue, not {@code null}
     * @return whether the issue was found
     */
    public boolean reveal(IssueKey key)
    {
        checkWidget();
        detailsOpen = false;
        fitDetails();
        if (table.select(key))
        {
            return true;
        }
        filter.clearSearch();
        choose(choices.withoutFilter().withTab(IssuesTab.WHOLE_PROJECT));
        return table.select(key);
    }

    /**
     * @return the selected issue, or {@code null}
     */
    public MergedIssue getSelectedIssue()
    {
        checkWidget();
        return model.page() == null ? table.selected() : null;
    }

    /** Copies the selected issue as text; for the global copy command of the workbench. */
    public void copySelection()
    {
        MergedIssue issue = getSelectedIssue();
        if (issue != null)
        {
            copy(new Clipboard(getDisplay()), presenter.copyText(issue, input));
        }
    }

    /**
     * Puts a text on the clipboard. Another program may hold the clipboard; then nothing is copied.
     *
     * @param clipboard the clipboard, disposed here, not {@code null}
     * @param text the text, not {@code null}
     * @return whether the text was copied
     */
    public static boolean copy(Clipboard clipboard, String text)
    {
        try
        {
            clipboard.setContents(new Object[] { text }, new Transfer[] { TextTransfer.getInstance() });
            return true;
        }
        catch (SWTError e)
        {
            if (e.code != DND.ERROR_CANNOT_SET_CLIPBOARD)
            {
                throw e;
            }
            return false;
        }
        finally
        {
            clipboard.dispose();
        }
    }

    /** Goes to the search field; for the global find command of the workbench. */
    public void focusSearch()
    {
        checkWidget();
        if (filter.getVisible())
        {
            filter.focusSearch();
        }
    }

    @Override
    public boolean setFocus()
    {
        checkWidget();
        if (model.page() != null)
        {
            return page.setFocus() || super.setFocus();
        }
        return detailsShownAlone() ? details.setFocus() : table.control().setFocus();
    }

    /** The shown model, for tests. */
    ViewModel model()
    {
        return model;
    }

    /** The list, for tests. */
    IssueTable table()
    {
        return table;
    }

    /**
     * @param listener gets the choices whenever the user changes them, not {@code null}
     */
    public void onChoice(Consumer<ViewChoices> listener)
    {
        choicesListener = listener;
    }

    /**
     * Adds a context menu to the list. {@link #getSelectedIssue()} tells what it is about.
     *
     * @param menus creates the menu for the list, not {@code null}
     */
    public void setContextMenu(Function<Control, Menu> menus)
    {
        table.control().setMenu(menus.apply(table.control()));
    }

    private void choose(ViewChoices newChoices)
    {
        choices = newChoices;
        choicesListener.accept(newChoices);
        detailsOpen = false;
        render(IssueTable.Change.VIEW);
    }

    private void render(IssueTable.Change change)
    {
        rules = presenter.rulesRevision();
        model = presenter.present(input, choices);
        header.show(model.header(), input);
        header.setVisible(model.page() == null || model.page().withHeader());
        boolean withFilter = model.page() == null || model.page().withFilter();
        filter.setVisible(withFilter);
        if (withFilter)
        {
            filter.show(model, choices.search(), choices.grouping());
        }
        banner.setVisible(model.banner() != null);
        if (model.banner() != null)
        {
            banner.show(model.banner());
            banner.apply(palette);
        }
        status.setTexts(model.status(), model.shortStatus(), model.statusHint());
        statusBar.setVisible(!model.status().isEmpty());
        table.show(model.list(), change);
        showDetails(table.selected());
        if (model.page() != null)
        {
            detailsOpen = false;
            page.show(model.page());
        }
        bodyStack.topControl = model.page() != null ? page : sash;
        fitDetails();
        layout(true);
        body.layout(true);
    }

    private void showDetails(MergedIssue issue)
    {
        filter.enableDetails(issue != null);
        if (issue == null)
        {
            details.clear();
        }
        else
        {
            details.show(presenter.details(issue, input));
        }
    }

    private boolean detailsShownAlone()
    {
        return !wide && detailsOpen;
    }

    private void fitDetails()
    {
        wide = getSize().x == 0 || getSize().x >= WIDE;
        detailsOpen &= !wide && table.selected() != null;
        filter.offerDetails(!wide && model != null && model.page() == null);
        details.offerBack(!wide);
        boolean list = wide || !detailsOpen;
        boolean pane = wide || detailsOpen;
        if (table.control().getVisible() != list || details.getVisible() != pane)
        {
            // The sash form gives the whole space to the only visible part.
            table.control().setVisible(list);
            details.setVisible(pane);
            sash.layout(true);
        }
    }

    private void toggleDetails()
    {
        detailsOpen = !detailsOpen;
        fitDetails();
        if (!detailsOpen)
        {
            table.control().setFocus();
        }
        else if (!details.focusOpen())
        {
            details.setFocus();
        }
    }

    private void run(DetailsPane.Command command)
    {
        MergedIssue issue = table.selected();
        if (command == DetailsPane.Command.BACK)
        {
            toggleDetails();
        }
        else if (issue != null)
        {
            switch (command)
            {
                case OPEN -> actions.openIssue(issue);
                case SUPPRESS -> actions.suppress(issue);
                default -> actions.openRule(issue.issue().ruleKey());
            }
        }
    }

    private void run(UserCommand command)
    {
        switch (command)
        {
            case CONNECT -> actions.connect();
            case WORK_WITHOUT_SERVER -> actions.workWithoutServer();
            case CONFIRM_PROJECT -> actions.confirmProposedProject();
            case CHOOSE_SERVER_PROJECT -> actions.chooseServerProject();
            case REFRESH -> actions.refresh();
            case CANCEL -> actions.cancel();
            case SETTINGS -> actions.openSettings();
            case RETRY_SERVER -> actions.retry(Failure.SERVER);
            case RETRY_LIVE -> actions.retry(Failure.LIVE);
            case SERVER_DETAILS -> actions.showDetails(Failure.SERVER);
            case LIVE_DETAILS -> actions.showDetails(Failure.LIVE);
            case ENABLE_LIVE -> actions.enableLive();
            case CHECK_PROJECT -> actions.checkProject();
            case HIDE_NOTICE -> actions.hideNotice();
            case SHOW_WHOLE_PROJECT -> openTab(IssuesTab.WHOLE_PROJECT);
            case CLEAR_FILTER ->
            {
                filter.clearSearch();
                choose(choices.withoutFilter());
            }
        }
    }

    private void openTab(IssuesTab tab)
    {
        choose(choices.withTab(tab));
        if (tab == IssuesTab.WHOLE_PROJECT)
        {
            actions.wholeProjectShown();
        }
    }

    private void checkTheme()
    {
        Palette current = Palette.of(table.control());
        if (!current.equals(palette))
        {
            getDisplay().asyncExec(() ->
            {
                if (!isDisposed())
                {
                    applyPalette(Palette.of(table.control()));
                }
            });
        }
    }

    private void applyPalette(Palette newPalette)
    {
        if (newPalette.equals(palette))
        {
            return;
        }
        palette = newPalette;
        setBackground(palette.line());
        for (Composite bar : new Composite[] { header, filter, statusBar })
        {
            bar.setBackground(palette.bar());
            bar.setForeground(palette.text());
        }
        filter.apply(palette);
        sash.setBackground(palette.bar());
        body.setBackground(palette.base());
        table.apply(palette);
        details.apply(palette);
        page.apply(palette);
        banner.apply(palette);
        redraw();
    }

    private void listenForFind(Control control)
    {
        control.addListener(SWT.KeyDown, this::keyDown);
        if (control instanceof Composite composite)
        {
            for (Control child : composite.getChildren())
            {
                listenForFind(child);
            }
        }
    }

    private void keyDown(Event event)
    {
        if (event.stateMask == SWT.MOD1 && Character.toLowerCase(event.keyCode) == 'f')
        {
            event.doit = false;
            focusSearch();
        }
        else if (event.keyCode == SWT.ESC && detailsShownAlone())
        {
            event.doit = false;
            toggleDetails();
        }
    }

    /** Applies what the user changes above the list. */
    private final class FilterHandler implements FilterBar.Handler
    {
        @Override
        public void tabChosen(IssuesTab tab)
        {
            openTab(tab);
        }

        @Override
        public void searchChanged(String text)
        {
            if (!text.equals(choices.search()))
            {
                choose(choices.withSearch(text));
            }
        }

        @Override
        public void severityToggled(SeverityGroup severity)
        {
            choose(choices.toggled(severity));
        }

        @Override
        public void groupingChosen(Grouping grouping)
        {
            choose(choices.withGrouping(grouping));
        }

        @Override
        public void detailsToggled()
        {
            toggleDetails();
        }

        @Override
        public void listWanted()
        {
            if (model.page() == null)
            {
                table.control().setFocus();
            }
        }
    }

    /** Applies what the user does with the rows. */
    private final class TableHandler implements IssueTable.Handler
    {
        @Override
        public void selected(MergedIssue issue)
        {
            showDetails(issue);
        }

        @Override
        public void opened(MergedIssue issue)
        {
            if (issue.path() != null)
            {
                actions.openIssue(issue);
            }
        }

        @Override
        public void expansionChanged(String group, boolean expanded)
        {
            choices = choices.withExpansion(group, expanded);
        }

        @Override
        public void copyWanted()
        {
            copySelection();
        }
    }

    /** The bars at their own heights with lines between them, the rest for the body. */
    private final class Rows extends Layout
    {
        @Override
        protected Point computeSize(Composite composite, int widthHint, int heightHint, boolean flushCache)
        {
            return new Point(widthHint != SWT.DEFAULT ? widthHint : 600, heightHint != SWT.DEFAULT ? heightHint : 300);
        }

        @Override
        protected void layout(Composite composite, boolean flushCache)
        {
            Rectangle area = composite.getClientArea();
            int y = 0;
            for (Control bar : new Control[] { header, banner, filter })
            {
                if (bar.getVisible())
                {
                    int height = bar.computeSize(area.width, SWT.DEFAULT).y;
                    bar.setBounds(0, y, area.width, height);
                    y += height + 1;
                }
            }
            int statusHeight = statusBar.getVisible() ? statusBar.computeSize(area.width, SWT.DEFAULT).y : 0;
            int bottom = area.height - (statusHeight > 0 ? statusHeight + 1 : 0);
            body.setBounds(0, y, area.width, Math.max(0, bottom - y));
            statusBar.setBounds(0, bottom + 1, area.width, statusHeight);
        }
    }

    /** The status with margins. */
    private final class StatusLine extends Layout
    {
        private static final int MARGIN = 10;

        private static final int VERTICAL = 3;

        @Override
        protected Point computeSize(Composite composite, int widthHint, int heightHint, boolean flushCache)
        {
            return new Point(widthHint != SWT.DEFAULT ? widthHint : 0,
                status.computeSize(SWT.DEFAULT, SWT.DEFAULT).y + 2 * VERTICAL);
        }

        @Override
        protected void layout(Composite composite, boolean flushCache)
        {
            Rectangle area = composite.getClientArea();
            status.setBounds(MARGIN, VERTICAL, Math.max(0, area.width - 2 * MARGIN), area.height - 2 * VERTICAL);
        }
    }
}
