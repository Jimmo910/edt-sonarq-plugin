/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.List;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.IssueProjection;
import ru.jimmo.edt.sonarq.core.state.LayerStatus;

/** Decides which page replaces the list when there is nothing to show in it. */
final class PagePresenter
{
    /**
     * @param live the failed live analysis, not {@code null}
     * @return what the user can do about it, never {@code null}
     */
    static List<ViewAction> liveFailure(LiveStatus live)
    {
        ViewAction retry = ViewAction.link(IssuesMessages.Action_Retry, UserCommand.RETRY_LIVE);
        ViewAction details = ViewAction.link(IssuesMessages.Action_Details, UserCommand.LIVE_DETAILS);
        return live.causedBySettings()
            ? List.of(ViewAction.link(IssuesMessages.Action_Settings, UserCommand.SETTINGS), retry, details)
            : List.of(retry, details);
    }

    private static PageModel liveFailurePage(LiveStatus live)
    {
        List<ViewAction> actions = new ArrayList<>(liveFailure(live));
        ViewAction first = actions.getFirst();
        actions.set(0, ViewAction.primary(first.label(), first.command()));
        return PageModel.belowHeader(IssuesMessages.Page_LiveFailed, lines(sentence(live.note())),
            actions.toArray(ViewAction[]::new));
    }

    /**
     * @param connection the failed connection, not {@code null}
     * @return what the user can do about it, never {@code null}
     */
    static List<ViewAction> failure(ConnectionStatus connection)
    {
        ViewAction first = switch (connection.kind())
        {
            case DENIED -> ViewAction.link(IssuesMessages.Action_Settings, UserCommand.CONNECT);
            case MISSING -> ViewAction.link(IssuesMessages.Action_Choose, UserCommand.CHOOSE_SERVER_PROJECT);
            default -> ViewAction.link(IssuesMessages.Action_Retry, UserCommand.RETRY_SERVER);
        };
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
     * Tells whether the present texts of the changed modules were analysed, so that their silence proves something.
     *
     * @param input the data, not {@code null}
     * @param mine the issues of the changed files, not {@code null}
     * @return {@code false} when only the last full list is known for some of them
     */
    static boolean isChecked(ViewInput input, IssueProjection mine)
    {
        boolean live = input.live().kind() == LiveStatus.Kind.READY;
        if (live && input.live().note() != null)
        {
            // Some modules are left out, or the rules are not those of the server.
            return false;
        }
        // There is nothing to analyse in a deleted module.
        List<FileIssues> files = mine.files().stream().filter(file -> !(live && file.text() == null
            && file.liveState() == LiveState.NOT_ANALYSED && file.issues().isEmpty())).toList();
        return Coverage.of(files).checked() == files.size() && (live || !files.isEmpty());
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
            case STARTING -> PageModel.whole(IssuesMessages.format(IssuesMessages.Page_Starting, project), List.of())
                .withProgress(new RefreshProgress(0, 0));
            case SEARCHING -> PageModel.whole(IssuesMessages.format(IssuesMessages.Page_Searching, project),
                List.of(IssuesMessages.Page_Searching_Text),
                ViewAction.button(IssuesMessages.Action_Choose, UserCommand.CHOOSE_SERVER_PROJECT))
                .withProgress(new RefreshProgress(0, 0));
            case NOT_BOUND -> PageModel.whole(IssuesMessages.format(IssuesMessages.Page_NotBound, project),
                List.of(input.connection().problem() != null ? sentence(input.connection().problem())
                    : IssuesMessages.Page_NotBound_Text),
                ViewAction.primary(IssuesMessages.Action_Choose, UserCommand.CHOOSE_SERVER_PROJECT),
                ViewAction.link(IssuesMessages.Action_WithoutServer, UserCommand.WORK_WITHOUT_SERVER));
            case PROPOSED -> PageModel.whole(IssuesMessages.Page_Proposed,
                lines(IssuesMessages.format(IssuesMessages.Page_Proposed_Text, project,
                    input.connection().proposedProject()), sentence(input.connection().problem())),
                ViewAction.primary(IssuesMessages.Action_Yes, UserCommand.CONFIRM_PROJECT),
                ViewAction.button(IssuesMessages.Action_ChooseOther, UserCommand.CHOOSE_SERVER_PROJECT));
            case CONNECTED, UNREACHABLE, DENIED, MISSING, NOT_ANALYSED, FAILED, WITHOUT_SERVER -> null;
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
        if (input.progress() != null && input.progress().stopping())
        {
            return PageModel.belowHeader(IssuesMessages.Page_StoppingCheck,
                List.of(IssuesMessages.Page_StoppingCheck_Text)).withProgress(input.progress());
        }
        if (input.progress() != null)
        {
            return PageModel.belowHeader(IssuesMessages.Page_CheckingProject,
                List.of(checking(input.progress())),
                ViewAction.button(IssuesMessages.Action_Cancel, UserCommand.CANCEL)).withProgress(input.progress());
        }
        boolean changed = input.snapshot() != null && !input.snapshot().files().isEmpty();
        if (input.live().kind() != LiveStatus.Kind.DISABLED && (changed || input.connection().problem() != null))
        {
            return null;
        }
        ViewAction check = ViewAction.button(IssuesMessages.Action_CheckProject, UserCommand.CHECK_PROJECT);
        ViewAction connect = ViewAction.link(IssuesMessages.Action_Connect, UserCommand.CONNECT);
        return switch (input.live().kind())
        {
            case READY -> null;
            case PREPARING -> PageModel.belowHeader(IssuesMessages.Page_Preparing,
                List.of(input.live().note() != null ? sentence(input.live().note())
                    : IssuesMessages.Page_Preparing_Text)).withProgress(new RefreshProgress(0, 0));
            case FAILED -> liveFailurePage(input.live());
            case DISABLED -> PageModel.belowHeader(IssuesMessages.Page_LiveOff,
                lines(sentence(input.connection().problem()), IssuesMessages.Page_LiveOff_Text),
                ViewAction.primary(IssuesMessages.Action_EnableLive, UserCommand.ENABLE_LIVE), check, connect);
            case OFF -> PageModel.belowHeader(IssuesMessages.Page_LiveIdle, lines(sentence(input.live().note())),
                check, connect);
        };
    }

    /** One line in every stage: the page is kept then, and with it the focus on its button. */
    private static String checking(RefreshProgress progress)
    {
        if (progress.stage() != null)
        {
            return sentence(CheckTexts.full(progress)) + ' ' + IssuesMessages.Page_GoOn;
        }
        return progress.note() != null ? sentence(progress.note()) : IssuesMessages.Page_CheckingProject_Text;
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
                ViewAction.primary(IssuesMessages.Action_Settings, UserCommand.CONNECT), details);
            case MISSING -> PageModel.belowHeader(IssuesMessages.Page_Missing,
                List.of(IssuesMessages.Page_Missing_Text),
                ViewAction.primary(IssuesMessages.Action_Choose, UserCommand.CHOOSE_SERVER_PROJECT),
                ViewAction.button(IssuesMessages.Action_Retry, UserCommand.RETRY_SERVER), details);
            case NOT_ANALYSED -> PageModel.belowHeader(IssuesMessages.Page_NotAnalysed,
                List.of(IssuesMessages.Page_NotAnalysed_Text),
                ViewAction.primary(IssuesMessages.Action_Retry, UserCommand.RETRY_SERVER),
                ViewAction.button(IssuesMessages.Action_ChooseOther, UserCommand.CHOOSE_SERVER_PROJECT), details);
            case FAILED -> PageModel.belowHeader(IssuesMessages.Page_Failed, lines(problem),
                ViewAction.primary(IssuesMessages.Action_Retry, UserCommand.RETRY_SERVER),
                ViewAction.button(IssuesMessages.Action_Settings, UserCommand.CONNECT), details);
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
        if (input.listSource() == ListSource.UNCHECKED)
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_ProjectUnchecked,
                List.of(IssuesMessages.Page_ProjectUnchecked_Text),
                ViewAction.primary(IssuesMessages.Action_CheckProject, UserCommand.CHECK_PROJECT),
                ViewAction.link(IssuesMessages.Action_Connect, UserCommand.CONNECT));
        }
        PageModel unproven = unprovenPage(input, projection);
        if (unproven == null && input.live().kind() == LiveStatus.Kind.DISABLED
            && input.hasChanges())
        {
            unproven = listOnlyPage(input, IssuesMessages.Page_ProjectServerClean, false);
        }
        if (unproven == null && input.withoutServer()
            && (!input.provesClean() || !isComplete(input) || !input.unchecked().isEmpty()))
        {
            unproven = PageModel.insteadOfRows(IssuesMessages.Page_ProjectPartlyChecked, lines(incomplete(input)),
                ViewAction.primary(IssuesMessages.Action_CheckProject, UserCommand.CHECK_PROJECT));
        }
        return unproven != null ? unproven
            : PageModel.insteadOfRows(IssuesMessages.Page_ProjectClean, lines(incomplete(input)));
    }

    /**
     * The page of changes the last full list has no issues for, while their present texts were not analysed. It never
     * says that there are none.
     */
    private static PageModel listOnlyPage(ViewInput input, String serverTitle, boolean withWhole)
    {
        LiveStatus live = input.live();
        String title = switch (input.listSource())
        {
            case SERVER -> serverTitle;
            // An outdated empty check says nothing.
            case CHECK -> !input.provesClean() ? IssuesMessages.Page_NotFinished
                : input.isCheckCut() ? IssuesMessages.Page_CheckNotListed : IssuesMessages.Page_CheckClean;
            case NONE, UNCHECKED -> IssuesMessages.Page_NotFinished;
        };
        List<ViewAction> actions = new ArrayList<>();
        String later = IssuesMessages.Page_MineClean_NotLive;
        if (live.kind() == LiveStatus.Kind.DISABLED)
        {
            later = IssuesMessages.Page_MineClean_LiveOff;
            actions.add(ViewAction.link(IssuesMessages.Action_EnableLive, UserCommand.ENABLE_LIVE));
        }
        else if (live.note() != null)
        {
            later = sentence(live.note());
        }
        if (withWhole)
        {
            actions.addAll(List.of(showWhole(input)));
        }
        String count = withWhole ? whole(input) : ""; //$NON-NLS-1$
        return PageModel.insteadOfRows(title, lines(later, incomplete(input), count),
            actions.toArray(ViewAction[]::new));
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
                    coverage.total()), whole(input)), live == LiveStatus.Kind.READY ? unfinished(input, projection)
                        : ""), //$NON-NLS-1$
                showWhole(input));
        }
        if (coverage.notCompared() > 0)
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_NotCompared,
                lines(joined(coverage.note(false), whole(input))), showWhole(input));
        }
        return input.lacksList()
            ? PageModel.insteadOfRows(IssuesMessages.Page_NeverLoaded, lines(whole(input)), showWhole(input)) : null;
    }

    /** Says why a working live analysis has no results for some modules. */
    private static String unfinished(ViewInput input, IssueProjection projection)
    {
        boolean broken = projection.files().stream()
            .anyMatch(file -> file.liveState() == LiveState.FAILED && !input.skipped().contains(file.path()));
        return broken ? IssuesMessages.Page_NotFinished_Text : sentence(input.live().note());
    }

    private static PageModel modulePage(ViewInput input, IssueProjection projection)
    {
        if (input.openFile() == null)
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_NoModule,
                List.of(IssuesMessages.Page_NoModule_Text), showWhole(input));
        }
        LiveStatus.Kind live = input.live().kind();
        if (Coverage.of(projection.files()).awaited() > 0
            && (live == LiveStatus.Kind.READY || live == LiveStatus.Kind.PREPARING))
        {
            return PageModel.insteadOfRows(IssuesMessages.Page_ModuleChecking,
                List.of(IssuesMessages.Page_ModuleChecking_Text), showWhole(input));
        }
        PageModel unproven = unprovenPage(input, projection);
        boolean checkedLive = input.isCheckedLive(input.openFile());
        if (unproven == null && !checkedLive && input.withoutServer() && !isSeenByCheck(input))
        {
            return uncheckedModulePage(input);
        }
        if (unproven == null && input.isChanged(input.openFile())
            && !isChecked(input, projection))
        {
            unproven = listOnlyPage(input, IssuesMessages.Page_ModuleServerClean, true);
        }
        if (unproven == null && (!checkedLive || input.isCheckCut()) && !isComplete(input))
        {
            unproven = PageModel.insteadOfRows(
                input.withoutServer() ? IssuesMessages.Page_CheckNotListed : IssuesMessages.Page_ModuleNotListed,
                lines(incomplete(input), whole(input)), showWhole(input));
        }
        return unproven != null ? unproven : PageModel.insteadOfRows(IssuesMessages.Page_ModuleClean,
            lines(incomplete(input), whole(input)), showWhole(input));
    }

    /** Tells whether the check of the whole project saw the open module, even if its list lacks issues. */
    private static boolean isSeenByCheck(ViewInput input)
    {
        // An outdated check belongs to another branch, or a later one failed.
        LayerStatus check = input.issues().baseline();
        return input.hasList() && check.completeness() != Completeness.PARTIAL && !check.stale()
            && !input.uncovered().contains(input.openFile());
    }

    /** Tells whether the full list has everything that was found. */
    private static boolean isComplete(ViewInput input)
    {
        LayerStatus baseline = input.issues().baseline();
        LayerStatus mergeRequest = input.issues().mergeRequest();
        return (!baseline.isLoaded() || baseline.completeness() == Completeness.COMPLETE)
            && (!mergeRequest.isLoaded() || mergeRequest.completeness() == Completeness.COMPLETE);
    }

    /** Without a server neither the check of the whole project nor the live analysis has looked at the open module. */
    private static PageModel uncheckedModulePage(ViewInput input)
    {
        LiveStatus live = input.live();
        List<ViewAction> actions = new ArrayList<>();
        actions.add(ViewAction.primary(IssuesMessages.Action_CheckProject, UserCommand.CHECK_PROJECT));
        String reason = sentence(live.note());
        if (live.kind() == LiveStatus.Kind.DISABLED)
        {
            reason = IssuesMessages.Page_LiveOff_Module;
            actions.add(ViewAction.link(IssuesMessages.Action_EnableLive, UserCommand.ENABLE_LIVE));
        }
        else if (live.kind() == LiveStatus.Kind.FAILED)
        {
            actions.addAll(liveFailure(live));
        }
        actions.addAll(List.of(showWhole(input)));
        return PageModel.insteadOfRows(IssuesMessages.Page_ModuleUnchecked,
            lines(input.hasList() ? IssuesMessages.Page_ModuleUnchecked_Limited : "", reason, //$NON-NLS-1$
                whole(input)), actions.toArray(ViewAction[]::new));
    }

    /** Says why only the modules changed in this session are shown. */
    static String editedOnly(ViewInput input)
    {
        return joined(changesProblem(input), IssuesMessages.Status_EditedOnly);
    }

    private static String changesProblem(ViewInput input)
    {
        return switch (input.changesProblem())
        {
            case NONE, FAILED -> IssuesMessages.Page_MineUnknown_Failed;
            case CALCULATING -> IssuesMessages.Page_Calculating_Text;
            case NO_GIT -> IssuesMessages.Page_MineUnknown_NoGit;
            case NO_BASE -> IssuesMessages.Page_MineUnknown_NoBase;
            case NO_COMMITS -> IssuesMessages.Page_MineUnknown_NoCommits;
            case SHALLOW_CLONE -> IssuesMessages.Page_MineUnknown_Shallow;
            case NO_COMMON_HISTORY -> IssuesMessages.Page_MineUnknown_NoHistory;
        };
    }

    private static PageModel unknownChangesPage(ViewInput input)
    {
        boolean calculating = input.changesProblem() == ChangesProblem.CALCULATING;
        String title = calculating ? IssuesMessages.Page_Calculating : IssuesMessages.Page_MineUnknown;
        String text = calculating ? changesProblem(input)
            : joined(changesProblem(input), IssuesMessages.Page_MineUnknown_Later);
        if (input.listSource() == ListSource.UNCHECKED && !calculating)
        {
            return PageModel.insteadOfRows(title, lines(text, IssuesMessages.Status_ProjectUnchecked),
                ViewAction.primary(IssuesMessages.Action_CheckProject, UserCommand.CHECK_PROJECT));
        }
        return PageModel.insteadOfRows(title, lines(text, whole(input)), showWhole(input));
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
        if (!isChecked(input, projection))
        {
            return listOnlyPage(input, IssuesMessages.Page_MineServerClean, true);
        }
        int modules = Coverage.of(projection.files()).checked();
        String checked = modules > 0 ? IssuesMessages.format(IssuesMessages.Page_Checked, modules) : ""; //$NON-NLS-1$
        String clean = input.editedOnly() ? IssuesMessages.Page_EditedClean : IssuesMessages.Page_MineClean;
        // The live check leaves out some rules, so it does not prove that the check of the project found nothing.
        return PageModel.insteadOfRows(input.isCheckCut() ? IssuesMessages.Page_CheckNotListed : clean,
            lines(joined(checked, whole(input)), incomplete(input),
                input.editedOnly() ? changesProblem(input) : ""), //$NON-NLS-1$
            showWhole(input));
    }

    private static ViewAction[] showWhole(ViewInput input)
    {
        return input.issues().whole(input.changes()).counts().total() > 0
            ? new ViewAction[] { ViewAction.link(IssuesMessages.Action_ShowWhole, UserCommand.SHOW_WHOLE_PROJECT) }
            : new ViewAction[0];
    }

    /** The number of all issues, empty when there are none or the list lacks some. */
    private static String whole(ViewInput input)
    {
        int total = input.hasList() && !input.isCheckCut()
            ? input.issues().whole(input.changes()).counts().total() : 0;
        return total == 0 ? "" : IssuesMessages.format(IssuesMessages.Page_WholeCount, //$NON-NLS-1$
            IssuesMessages.count(total, IssuesMessages.Plural_Issues));
    }

    private static String incomplete(ViewInput input)
    {
        String missing = HeaderPresenter.incomplete(input);
        return missing.isEmpty() || input.withoutServer() ? missing : IssuesMessages.Page_IncompleteList;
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
