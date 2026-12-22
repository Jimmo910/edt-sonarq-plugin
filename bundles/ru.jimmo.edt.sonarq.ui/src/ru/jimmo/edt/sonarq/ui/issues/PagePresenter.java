/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.List;

import ru.jimmo.edt.sonarq.core.state.IssueProjection;

/** Decides which page replaces the list when there is nothing to show in it. */
final class PagePresenter
{
    /**
     * @return what the user can do when the live analysis failed, never {@code null}
     */
    static List<ViewAction> liveFailure()
    {
        return List.of(ViewAction.link(IssuesMessages.Action_Retry, UserCommand.RETRY_LIVE),
            ViewAction.link(IssuesMessages.Action_Details, UserCommand.LIVE_DETAILS));
    }

    /**
     * @param connection the failed connection, not {@code null}
     * @return what the user can do about it, never {@code null}
     */
    static List<ViewAction> failure(ConnectionStatus connection)
    {
        ViewAction first = connection.kind() == ConnectionStatus.Kind.DENIED
            ? ViewAction.link(IssuesMessages.Action_Settings, UserCommand.SETTINGS)
            : ViewAction.link(IssuesMessages.Action_Retry, UserCommand.RETRY_SERVER);
        return List.of(first, ViewAction.link(IssuesMessages.Action_Details, UserCommand.SERVER_DETAILS));
    }

    /**
     * @param problem a sentence, possibly without a full stop, or {@code null}
     * @return the sentence with a full stop, empty for {@code null}
     */
    static String sentence(String problem)
    {
        if (problem == null || problem.isBlank())
        {
            return ""; //$NON-NLS-1$
        }
        String text = problem.strip();
        return ".!?".indexOf(text.charAt(text.length() - 1)) >= 0 ? text : text + '.'; //$NON-NLS-1$
    }

    /**
     * @param input the data, not {@code null}
     * @return the page of a project without any issues to choose from, or {@code null} when there are some
     */
    PageModel projectPage(ViewInput input)
    {
        if (input.project() == null)
        {
            return PageModel.whole(IssuesMessages.Page_NoProject, List.of(IssuesMessages.Page_NoProject_Text));
        }
        if (input.hasContent())
        {
            return null;
        }
        PageModel setup = setupPage(input);
        if (setup != null)
        {
            return setup;
        }
        if (input.withoutServer())
        {
            return pageWithoutServer(input);
        }
        return pageWithoutList(input);
    }

    private static PageModel setupPage(ViewInput input)
    {
        String project = input.project();
        return switch (input.connection().kind())
        {
            case NOT_CONFIGURED -> PageModel.whole(IssuesMessages.format(IssuesMessages.Page_Connect, project),
                List.of(IssuesMessages.Page_Connect_Text),
                ViewAction.primary(IssuesMessages.Action_Connect, UserCommand.CONNECT),
                ViewAction.link(IssuesMessages.Action_WithoutServer, UserCommand.WORK_WITHOUT_SERVER))
                .withSteps(connectSteps(input.connection().server()));
            case SEARCHING -> PageModel.whole(IssuesMessages.Page_Searching,
                List.of(IssuesMessages.Page_Searching_Text),
                ViewAction.button(IssuesMessages.Action_Choose, UserCommand.CHOOSE_SERVER_PROJECT))
                .withProgress(new RefreshProgress(0, 0));
            case NOT_BOUND -> PageModel.whole(IssuesMessages.Page_NotBound,
                List.of(IssuesMessages.format(IssuesMessages.Page_NotBound_Text, project)),
                ViewAction.primary(IssuesMessages.Action_Choose, UserCommand.CHOOSE_SERVER_PROJECT),
                ViewAction.link(IssuesMessages.Action_WithoutServer, UserCommand.WORK_WITHOUT_SERVER));
            case PROPOSED -> PageModel.whole(IssuesMessages.Page_Proposed,
                List.of(IssuesMessages.format(IssuesMessages.Page_Proposed_Text, project,
                    input.connection().proposedProject())),
                ViewAction.primary(IssuesMessages.Action_Yes, UserCommand.CONFIRM_PROJECT),
                ViewAction.button(IssuesMessages.Action_ChooseOther, UserCommand.CHOOSE_SERVER_PROJECT));
            case CONNECTED, UNREACHABLE, DENIED, WITHOUT_SERVER -> null;
        };
    }

    private static List<PageModel.Step> connectSteps(String server)
    {
        return List.of(
            new PageModel.Step(IssuesMessages.Page_Connect_Server,
                server != null ? server : IssuesMessages.Page_Connect_ServerNone),
            new PageModel.Step(IssuesMessages.Page_Connect_ServerProject,
                IssuesMessages.Page_Connect_ServerProjectNone));
    }

    private static PageModel pageWithoutServer(ViewInput input)
    {
        boolean hasIssues = input.snapshot() != null && !input.snapshot().files().isEmpty();
        if (hasIssues)
        {
            return null;
        }
        ViewAction connect = ViewAction.link(IssuesMessages.Action_Connect, UserCommand.CONNECT);
        return switch (input.live().kind())
        {
            case READY -> null;
            case PREPARING -> PageModel.belowHeader(IssuesMessages.Page_Preparing,
                List.of(IssuesMessages.Page_Preparing_Text)).withProgress(new RefreshProgress(0, 0));
            case FAILED -> PageModel.belowHeader(IssuesMessages.Page_LiveFailed,
                lines(sentence(input.live().problem())),
                ViewAction.primary(IssuesMessages.Action_Retry, UserCommand.RETRY_LIVE),
                ViewAction.link(IssuesMessages.Action_Details, UserCommand.LIVE_DETAILS));
            case OFF -> PageModel.belowHeader(IssuesMessages.Page_LiveOff,
                List.of(IssuesMessages.Page_LiveOff_Text),
                ViewAction.button(IssuesMessages.Action_Settings, UserCommand.SETTINGS), connect);
        };
    }

    private static PageModel pageWithoutList(ViewInput input)
    {
        RefreshProgress progress = input.progress();
        if (progress != null)
        {
            String text = progress.total() <= 0 ? IssuesMessages.Page_Loading_Text
                : IssuesMessages.format(IssuesMessages.Page_Loading_Of, progress.loaded(), progress.total());
            return PageModel.belowHeader(IssuesMessages.Page_Loading, List.of(text),
                ViewAction.button(IssuesMessages.Action_Cancel, UserCommand.CANCEL)).withProgress(progress);
        }
        ViewAction details = ViewAction.link(IssuesMessages.Action_Details, UserCommand.SERVER_DETAILS);
        String problem = sentence(input.connection().problem());
        return switch (input.connection().kind())
        {
            case UNREACHABLE -> PageModel.belowHeader(IssuesMessages.Page_Unreachable,
                lines(problem, IssuesMessages.Page_Unreachable_Text),
                ViewAction.primary(IssuesMessages.Action_Retry, UserCommand.RETRY_SERVER), details);
            case DENIED -> PageModel.belowHeader(IssuesMessages.Page_Denied,
                lines(problem, IssuesMessages.Page_Denied_Text),
                ViewAction.primary(IssuesMessages.Action_Settings, UserCommand.SETTINGS), details);
            default -> PageModel.belowHeader(IssuesMessages.Page_NeverLoaded,
                List.of(IssuesMessages.Page_NeverLoaded_Text),
                ViewAction.primary(IssuesMessages.Action_Load, UserCommand.REFRESH));
        };
    }

    /**
     * @param input the data, not {@code null}
     * @param choices the open tab and the filter, not {@code null}
     * @param projection the issues of the tab, not {@code null}
     * @param shown the number of rows after filtering
     * @return the page shown instead of the rows, or {@code null} when there are rows
     */
    PageModel tabPage(ViewInput input, ViewChoices choices, IssueProjection projection, int shown)
    {
        if (shown > 0)
        {
            return null;
        }
        int total = projection.counts().total();
        if (total > 0)
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_FilterEmpty,
                List.of(IssuesMessages.format(IssuesMessages.Page_FilterEmpty_Text,
                    IssuesMessages.count(total, IssuesMessages.Plural_Issues))),
                ViewAction.link(IssuesMessages.Action_ClearFilter, UserCommand.CLEAR_FILTER));
        }
        return switch (choices.tab())
        {
            case OPEN_MODULE -> modulePage(input, projection);
            case MY_CHANGES -> projection.known() ? changesPage(input, projection) : unknownChangesPage(input);
            case WHOLE_PROJECT -> projectCleanPage(input, projection);
        };
    }

    private static PageModel projectCleanPage(ViewInput input, IssueProjection projection)
    {
        PageModel unproven = unprovenPage(input, projection);
        return unproven != null ? unproven : PageModel.insteadOfRows(IssuesMessages.Page_ProjectClean,
            lines(input.withoutServer() ? IssuesMessages.Page_ProjectClean_WithoutServer : incomplete(input)));
    }

    /**
     * @return the page of a tab without issues that cannot be called clean, {@code null} when it can
     */
    private static PageModel unprovenPage(ViewInput input, IssueProjection projection)
    {
        Coverage coverage = Coverage.of(projection.files());
        LiveStatus.Kind live = input.live().kind();
        if (coverage.awaited() > 0 && (live == LiveStatus.Kind.READY || live == LiveStatus.Kind.PREPARING))
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_Checking,
                List.of(IssuesMessages.format(IssuesMessages.Page_Checking_Text, coverage.checked(),
                    coverage.total())),
                showWhole(input));
        }
        if (coverage.unfinished() > 0)
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_NotFinished,
                lines(joined(IssuesMessages.format(IssuesMessages.Page_CheckedOf, coverage.checked(),
                    coverage.total()), whole(input)),
                    coverage.broken() > 0 && live == LiveStatus.Kind.READY ? IssuesMessages.Page_NotFinished_Text
                        : ""), //$NON-NLS-1$
                showWhole(input));
        }
        if (coverage.notCompared() > 0)
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_NotCompared,
                lines(joined(coverage.note(false), whole(input))), showWhole(input));
        }
        return input.lacksServerData()
            ? PageModel.insteadOfRows(IssuesMessages.Page_NeverLoaded, lines(whole(input)), showWhole(input)) : null;
    }

    private static PageModel modulePage(ViewInput input, IssueProjection projection)
    {
        if (input.openFile() == null)
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_NoModule,
                List.of(IssuesMessages.Page_NoModule_Text), showWhole(input));
        }
        PageModel unproven = unprovenPage(input, projection);
        return unproven != null ? unproven : PageModel.insteadOfRows(IssuesMessages.Page_ModuleClean,
            lines(incomplete(input), whole(input)), showWhole(input));
    }

    private static PageModel unknownChangesPage(ViewInput input)
    {
        String reason = switch (input.changesProblem())
        {
            case NONE, FAILED -> IssuesMessages.Page_MineUnknown_Failed;
            case CALCULATING -> IssuesMessages.Page_Calculating_Text;
            case NO_GIT -> IssuesMessages.Page_MineUnknown_NoGit;
            case NO_BASE -> IssuesMessages.Page_MineUnknown_NoBase;
            case NO_COMMITS -> IssuesMessages.Page_MineUnknown_NoCommits;
            case SHALLOW_CLONE -> IssuesMessages.Page_MineUnknown_Shallow;
            case NO_COMMON_HISTORY -> IssuesMessages.Page_MineUnknown_NoHistory;
        };
        String title = input.changesProblem() == ChangesProblem.CALCULATING ? IssuesMessages.Page_Calculating
            : IssuesMessages.Page_MineUnknown;
        return PageModel.insteadOfRows(title, lines(reason, whole(input)), showWhole(input));
    }

    /** Says that there are no issues only as far as it is known. */
    private static PageModel changesPage(ViewInput input, IssueProjection projection)
    {
        int changed = projection.files().size();
        if (changed == 0 && input.changes().paths().isEmpty())
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_MineNone,
                lines(IssuesMessages.Page_MineNone_Text, whole(input)), showWhole(input));
        }
        PageModel unproven = unprovenPage(input, projection);
        if (unproven != null)
        {
            return unproven;
        }
        int checked = Coverage.of(projection.files()).checked();
        String checkedText = changed > 0 && checked == changed
            ? IssuesMessages.format(IssuesMessages.Page_Checked, checked) : IssuesMessages.Page_MineClean_NotLive;
        return PageModel.insteadOfRows(IssuesMessages.Page_MineClean,
            lines(joined(checkedText, whole(input)), incomplete(input)), showWhole(input));
    }

    private static ViewAction[] showWhole(ViewInput input)
    {
        return input.issues().whole(input.changes()).counts().total() > 0
            ? new ViewAction[] { ViewAction.link(IssuesMessages.Action_ShowWhole, UserCommand.SHOW_WHOLE_PROJECT) }
            : new ViewAction[0];
    }

    private static String whole(ViewInput input)
    {
        int total = input.issues().whole(input.changes()).counts().total();
        return total == 0 ? "" : IssuesMessages.format(IssuesMessages.Page_WholeCount, //$NON-NLS-1$
            IssuesMessages.count(total, IssuesMessages.Plural_Issues));
    }

    private static String incomplete(ViewInput input)
    {
        return HeaderPresenter.incomplete(input).isEmpty() ? "" : IssuesMessages.Page_IncompleteList; //$NON-NLS-1$
    }

    private static String joined(String first, String second)
    {
        return (first + ' ' + second).strip();
    }

    private static List<String> lines(String... lines)
    {
        List<String> result = new ArrayList<>(List.of(lines));
        result.removeIf(String::isEmpty);
        return result;
    }
}
