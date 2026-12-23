/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.LiveMode;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.Novelty;
import ru.jimmo.edt.sonarq.core.merge.SeverityCounts;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;
import ru.jimmo.edt.sonarq.core.state.IssueProjection;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;

/**
 * Decides everything the issues view shows. Has no widgets and keeps no state but the names it already wrote, so
 * the same input always gives the same output. Not thread-safe.
 */
public final class IssuesPresenter
{
    private static final String SPACE = " "; //$NON-NLS-1$

    private final RuleTexts rules;

    private final IssueFormatter formatter;

    private final IssueGrouper grouper;

    private final HeaderPresenter headers;

    private final PagePresenter pages = new PagePresenter();

    /**
     * @param rules the names and descriptions of the rules, not {@code null}
     * @param clock the current time and the time zone of the user, not {@code null}
     */
    public IssuesPresenter(RuleTexts rules, Clock clock)
    {
        this.rules = rules;
        formatter = new IssueFormatter(rules);
        grouper = new IssueGrouper(formatter);
        headers = new HeaderPresenter(new LoadTime(clock));
    }

    /**
     * Builds the whole view.
     *
     * @param input the data, not {@code null}
     * @param choices what the user chose, not {@code null}
     * @return what to show, never {@code null}
     */
    public ViewModel present(ViewInput input, ViewChoices choices)
    {
        HeaderModel header = headers.header(input);
        PageModel page = pages.projectPage(input);
        if (page != null)
        {
            return new ViewModel(header, null, List.of(), List.of(), IssueList.EMPTY,
                "", "", "", page); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        }
        IssueProjection projection = projection(input, choices.tab());
        IssueList list = grouper.group(projection, choices);
        boolean partial = lacksIssues(input, choices.tab(), projection);
        List<ChipModel> chips = Arrays.stream(SeverityGroup.values()).map(severity -> new ChipModel(severity,
            severity.in(projection.counts()), partial && severity.isCutIn(input.issues().baseline()),
            !choices.hidden().contains(severity))).toList();
        String status = status(input, choices, projection, list, false);
        String brief = status(input, choices, projection, list, true);
        // A visible line is never blank: the long text is cut when there is no short one.
        return new ViewModel(header, headers.banner(input), tabs(input, choices.tab()), chips, list, status,
            brief.isEmpty() ? status : brief, (status + '\n' + coverage(input).hint()).strip(),
            pages.tabPage(input, choices, projection, list.shown()));
    }

    /**
     * @return another object as soon as the names and descriptions of the rules have changed, never {@code null}
     */
    public Object rulesRevision()
    {
        return rules.revision();
    }

    /**
     * Builds the view again when nothing but the numbers or the stage of a running refresh changed. The list is not
     * built again.
     *
     * @param shown the view for the earlier progress, not {@code null}
     * @param input the data with the new progress, not {@code null}
     * @return what to show, never {@code null}
     */
    public ViewModel withProgress(ViewModel shown, ViewInput input)
    {
        PageModel page = pages.projectPage(input);
        return new ViewModel(headers.header(input), shown.banner(), shown.tabs(), shown.chips(), shown.list(),
            shown.status(), shown.shortStatus(), shown.statusHint(), page != null ? page : shown.page());
    }

    /**
     * @param issue an issue of the list, not {@code null}
     * @param input the data the list was built from, not {@code null}
     * @return the texts of its row, never {@code null}
     */
    public RowTexts row(MergedIssue issue, ViewInput input)
    {
        return formatter.row(issue, input.listSource());
    }

    /**
     * @param issue an issue of the list, not {@code null}
     * @param input the data the list was built from, not {@code null}
     * @return its details, never {@code null}
     */
    public IssueDetails details(MergedIssue issue, ViewInput input)
    {
        return formatter.details(issue, input.listSource());
    }

    /**
     * @param issue an issue of the list, not {@code null}
     * @param input the data the list was built from, not {@code null}
     * @return the text for the clipboard, never {@code null}
     */
    public String copyText(MergedIssue issue, ViewInput input)
    {
        return formatter.copyText(issue, input.listSource());
    }

    /**
     * @param issue an issue, not {@code null}
     * @return whether a suppression comment can be placed
     */
    public static boolean canSuppress(MergedIssue issue)
    {
        return IssueFormatter.canSuppress(issue);
    }

    private static IssueProjection projection(ViewInput input, IssuesTab tab)
    {
        ProjectIssuesSnapshot snapshot = input.issues();
        ChangeScope changes = input.changes();
        return switch (tab)
        {
            case OPEN_MODULE ->
            {
                String path = input.openFile() != null ? input.openFile() : ""; //$NON-NLS-1$
                Map<String, LiveState> unread = input.unread();
                unread.keySet().retainAll(Set.of(path));
                yield withUnread(snapshot.file(path, changes), unread);
            }
            case MY_CHANGES -> withUnread(snapshot.changes(changes), input.unread());
            case WHOLE_PROJECT -> withUnread(snapshot.whole(changes), input.unread());
        };
    }

    /** Shows the changed modules without a live result as awaited or not checked ones. */
    private static IssueProjection withUnread(IssueProjection known, Map<String, LiveState> unread)
    {
        if (!known.known() || unread.isEmpty())
        {
            return known;
        }
        Map<String, FileIssues> files = new TreeMap<>();
        known.files().forEach(file -> files.put(file.path(), file));
        unread.forEach((path, state) ->
        {
            FileIssues file = files.get(path);
            files.put(path, file == null
                ? new FileIssues(path, null, List.of(), List.of(), state, LiveMode.NONE, false, SeverityCounts.ZERO)
                : new FileIssues(path, file.text(), file.issues(), file.hidden(), state, file.liveMode(),
                    file.stale(), file.counts()));
        });
        return new IssueProjection(true, List.copyOf(files.values()), known.withoutFile(), known.counts(),
            known.fixedLocally());
    }

    private static List<TabModel> tabs(ViewInput input, IssuesTab selected)
    {
        List<TabModel> tabs = new ArrayList<>();
        for (IssuesTab tab : IssuesTab.values())
        {
            IssueProjection projection = projection(input, tab);
            boolean known = projection.known() && (projection.counts().total() > 0 || isResult(input, tab));
            tabs.add(new TabModel(tab, title(tab), shortTitle(tab),
                known ? projection.counts().total() : TabModel.UNKNOWN, lacksIssues(input, tab, projection),
                tab == selected));
        }
        return tabs;
    }

    /**
     * Tells whether the check of the whole project may have found issues for a tab that did not fit into its list. A
     * module that is checked live has them all.
     */
    private static boolean lacksIssues(ViewInput input, IssuesTab tab, IssueProjection projection)
    {
        return input.isCheckCut() && switch (tab)
        {
            case OPEN_MODULE -> input.openFile() != null && !input.isCheckedLive(input.openFile());
            case MY_CHANGES -> projection.files().stream().anyMatch(file -> !input.isCheckedLive(file.path()));
            case WHOLE_PROJECT -> true;
        };
    }

    /** Tells whether zero issues in a tab are a result, and not the lack of one. */
    private static boolean isResult(ViewInput input, IssuesTab tab)
    {
        return switch (tab)
        {
            case OPEN_MODULE -> input.openFile() != null
                && (input.provesClean() || input.isCheckedLive(input.openFile()));
            case MY_CHANGES -> true;
            case WHOLE_PROJECT -> input.provesClean();
        };
    }

    private static String title(IssuesTab tab)
    {
        return switch (tab)
        {
            case OPEN_MODULE -> IssuesMessages.Tab_Module;
            case MY_CHANGES -> IssuesMessages.Tab_Mine;
            case WHOLE_PROJECT -> IssuesMessages.Tab_Whole;
        };
    }

    private static String shortTitle(IssuesTab tab)
    {
        return switch (tab)
        {
            case OPEN_MODULE -> IssuesMessages.Tab_Module_Short;
            case MY_CHANGES -> IssuesMessages.Tab_Mine_Short;
            case WHOLE_PROJECT -> IssuesMessages.Tab_Whole_Short;
        };
    }

    /**
     * What is missing comes first: the end of the line may be cut in a narrow panel. The changed modules are summed
     * up only on their own tab.
     */
    private static String status(ViewInput input, ViewChoices choices, IssueProjection projection, IssueList list,
        boolean brief)
    {
        List<String> parts = new ArrayList<>();
        parts.add(HeaderPresenter.incomplete(input));
        if (choices.isFiltered())
        {
            parts.add(IssuesMessages.format(IssuesMessages.Status_Shown, list.shown(),
                projection.counts().total()));
        }
        IssueProjection mine = projection(input, IssuesTab.MY_CHANGES);
        Coverage coverage = coverage(input);
        if (mine.known())
        {
            boolean clean = coverage.full() && !input.lacksList();
            boolean summed = choices.tab() == IssuesTab.MY_CHANGES && (mine.counts().total() > 0 || clean);
            parts.add(summed ? mineInWords(input, mine) : ""); //$NON-NLS-1$
            // In a narrow panel there is no room for both the removed issues and a restriction.
            parts.add(brief && !coverage.full() ? "" : fixedInWords(input, projection, brief)); //$NON-NLS-1$
        }
        else if (parts.getFirst().isEmpty() && input.listSource() != ListSource.UNCHECKED)
        {
            int total = input.issues().whole(input.changes()).counts().total();
            parts.add(total > 0 || coverage.full() && input.provesClean()
                ? IssuesMessages.format(IssuesMessages.Status_Whole, issues(total)) : ""); //$NON-NLS-1$
        }
        if (input.listSource() == ListSource.UNCHECKED
            && (!mine.known() || choices.tab() == IssuesTab.WHOLE_PROJECT))
        {
            parts.add(IssuesMessages.Status_ProjectUnchecked);
        }
        parts.add(coverage.note(brief));
        if (!brief)
        {
            parts.add(input.live().kind() == LiveStatus.Kind.READY ? PagePresenter.sentence(input.live().note())
                : ""); //$NON-NLS-1$
            // The other tabs show modules nobody changed too.
            parts.add(choices.tab() == IssuesTab.MY_CHANGES && input.editedOnly() ? PagePresenter.editedOnly(input)
                : ""); //$NON-NLS-1$
            parts.add(PagePresenter.sentence(input.scopeNote()));
        }
        parts.removeIf(String::isEmpty);
        return String.join(SPACE, parts);
    }

    /** Covers the changed modules, or all of them while it is not known which ones the user changed. */
    private static Coverage coverage(ViewInput input)
    {
        IssueProjection mine = projection(input, IssuesTab.MY_CHANGES);
        return Coverage.of((mine.known() ? mine : projection(input, IssuesTab.WHOLE_PROJECT)).files());
    }

    private static String mineInWords(ViewInput input, IssueProjection mine)
    {
        int total = mine.counts().total();
        int fresh = 0;
        for (FileIssues file : mine.files())
        {
            for (MergedIssue issue : file.issues())
            {
                fresh += issue.novelty() == Novelty.NEW ? 1 : 0;
            }
        }
        if (total == 0)
        {
            if (PagePresenter.isChecked(input, mine))
            {
                return IssuesMessages.Status_MineClean;
            }
            return input.listSource() == ListSource.SERVER ? IssuesMessages.Status_MineServerClean : ""; //$NON-NLS-1$
        }
        return fresh == 0 ? IssuesMessages.format(IssuesMessages.Status_Mine, issues(total))
            : IssuesMessages.format(IssuesMessages.Status_MineNew, issues(total),
                IssuesMessages.count(fresh, IssuesMessages.Plural_New));
    }

    /**
     * Counts only what a current result confirms: an outdated one may be wrong about the present text, and in a module
     * the user did not change the local copy may be older than the analysed one.
     */
    private static String fixedInWords(ViewInput input, IssueProjection shown, boolean brief)
    {
        int fixed = shown.files().stream()
            .filter(file -> !file.stale() && input.changes().paths().contains(file.path()))
            .mapToInt(file -> file.hidden().size()).sum();
        return !input.hasList() || fixed == 0 ? "" //$NON-NLS-1$
            : IssuesMessages.format(brief ? IssuesMessages.Status_FixedShort : IssuesMessages.Status_Fixed, fixed);
    }

    private static String issues(int number)
    {
        return IssuesMessages.count(number, IssuesMessages.Plural_Issues);
    }
}
