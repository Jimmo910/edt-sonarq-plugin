/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.time.Instant;
import java.util.List;

import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.LayerStatus;
import ru.jimmo.edt.sonarq.ui.issues.HeaderModel.Dot;

/** Decides what the first line, the banner and the last line of the view say. */
final class HeaderPresenter
{
    private static final String EMPTY = ""; //$NON-NLS-1$

    private static final String SPACE = " "; //$NON-NLS-1$

    private final LoadTime time;

    /**
     * @param time writes the time of loading, not {@code null}
     */
    HeaderPresenter(LoadTime time)
    {
        this.time = time;
    }

    HeaderModel header(ViewInput input)
    {
        State state = state(input);
        // Without a server there is no analysed branch.
        ScopeOption scope = input.withoutServer() ? null : input.scope();
        // While the analysis is being prepared, its note is a part of the state.
        String note = input.live().kind() != LiveStatus.Kind.PREPARING ? input.live().note() : null;
        String hint = String.join("\n", state.text, PagePresenter.sentence(note), //$NON-NLS-1$
            PagePresenter.sentence(input.scopeNote()), hotspots(input));
        String action = input.progress() != null ? IssuesMessages.Action_Cancel
            : input.withoutServer() ? IssuesMessages.Action_CheckProject : IssuesMessages.Action_Refresh;
        return new HeaderModel(input.project() != null ? input.project() : EMPTY,
            scope != null ? scope.label() : null, scope != null ? scope.shortLabel() : null,
            scope != null ? (scope.label() + '\n' + PagePresenter.sentence(input.scopeNote())).strip() : EMPTY,
            state.dot, state.text, state.brief, hint.replaceAll("\n+", "\n").strip(), //$NON-NLS-1$ //$NON-NLS-2$
            action, input.progress() != null, input.progress() != null && input.progress().stopping());
    }

    /** What the server did not tell about security hotspots; not a reason for a warning. */
    private static String hotspots(ViewInput input)
    {
        if (!input.hasList())
        {
            return EMPTY;
        }
        LayerStatus baseline = input.snapshot().baseline();
        LayerStatus shown = baseline.isLoaded() ? baseline : input.snapshot().mergeRequest();
        if (shown.hotspots() == null)
        {
            return IssuesMessages.State_HotspotsRefused;
        }
        return shown.hotspots() == Completeness.COMPLETE ? EMPTY : IssuesMessages.State_HotspotsPartial;
    }

    /** The state in words, long and short. */
    private record State(Dot dot, String text, String brief)
    {
    }

    private State state(ViewInput input)
    {
        if (input.progress() != null)
        {
            if (input.progress().stopping())
            {
                return new State(Dot.BUSY, IssuesMessages.State_Stopping, IssuesMessages.State_Stopping);
            }
            return input.withoutServer()
                ? new State(Dot.BUSY, CheckTexts.full(input.progress()), CheckTexts.brief(input.progress()))
                : loading(input.progress());
        }
        if (input.withoutServer())
        {
            return withoutServer(input);
        }
        if (input.connection().kind() == ConnectionStatus.Kind.SEARCHING)
        {
            return new State(Dot.BUSY, IssuesMessages.State_Searching, IssuesMessages.State_Searching);
        }
        if (!input.hasList())
        {
            return new State(Dot.NONE, IssuesMessages.State_NotLoaded, IssuesMessages.State_NotLoaded);
        }
        Instant loaded = LoadTime.of(input.snapshot());
        String from = IssuesMessages.format(IssuesMessages.State_From, time.from(loaded));
        if (input.connection().kind() != ConnectionStatus.Kind.CONNECTED)
        {
            return new State(Dot.WARNING, from, from);
        }
        if (input.snapshot().baseline().stale() || input.snapshot().mergeRequest().stale())
        {
            return new State(Dot.WARNING, IssuesMessages.format(IssuesMessages.State_Outdated, time.from(loaded)),
                from);
        }
        if (!incomplete(input).isEmpty())
        {
            return new State(Dot.WARNING,
                IssuesMessages.format(IssuesMessages.State_Incomplete, time.at(loaded)), time.brief(loaded));
        }
        return withLive(IssuesMessages.format(IssuesMessages.State_Server, time.at(loaded)), time.brief(loaded),
            input.live(), Dot.GOOD);
    }

    private static State loading(RefreshProgress progress)
    {
        if (progress.scope() != null)
        {
            return loadingOther(progress.scope(), progress);
        }
        return progress.total() <= 0
            ? new State(Dot.BUSY, IssuesMessages.State_Loading, IssuesMessages.State_Loading)
            : new State(Dot.BUSY,
                IssuesMessages.format(IssuesMessages.State_LoadingOf, progress.loaded(), progress.total()),
                IssuesMessages.format(IssuesMessages.State_LoadingShort, progress.loaded(), progress.total()));
    }

    /** Another branch or merge request than the shown one is being loaded. */
    private static State loadingOther(ScopeOption scope, RefreshProgress progress)
    {
        if (scope.mergeRequest() != null)
        {
            // First comes the whole list of its branch, so the numbers are not those of the merge request.
            String request = IssuesMessages.format(IssuesMessages.State_LoadingRequest, scope.mergeRequest());
            return new State(Dot.BUSY, request, request);
        }
        String branch = IssuesMessages.format(IssuesMessages.State_LoadingBranch, scope.name());
        return new State(Dot.BUSY, progress.total() <= 0 ? branch
            : IssuesMessages.format(IssuesMessages.State_LoadingScopeOf, branch, progress.loaded(), progress.total()),
            IssuesMessages.State_LoadingBranchShort);
    }

    private State withoutServer(ViewInput input)
    {
        if (!input.hasList())
        {
            return withLive(IssuesMessages.State_WithoutServer, IssuesMessages.State_WithoutServer, input.live(),
                Dot.NONE);
        }
        Instant checked = LoadTime.of(input.snapshot());
        if (input.snapshot().baseline().stale())
        {
            return new State(Dot.WARNING,
                IssuesMessages.format(IssuesMessages.State_CheckOutdated, time.at(checked)), time.brief(checked));
        }
        return withLive(IssuesMessages.format(IssuesMessages.State_Checked, time.at(checked)), time.brief(checked),
            input.live(), Dot.GOOD);
    }

    /** Adds what the live analysis does to the state of the list. */
    private static State withLive(String list, String brief, LiveStatus live, Dot idle)
    {
        return switch (live.kind())
        {
            case OFF -> new State(idle, list, brief);
            case DISABLED -> new State(idle, IssuesMessages.format(IssuesMessages.State_LiveDisabled, list), brief);
            case READY -> new State(Dot.GOOD, IssuesMessages.format(IssuesMessages.State_Live, list), brief);
            case PREPARING -> new State(Dot.BUSY, IssuesMessages.format(IssuesMessages.State_Preparing, list,
                live.note() != null ? live.note() : IssuesMessages.State_PreparingLong),
                IssuesMessages.State_PreparingShort);
            case FAILED ->
                new State(Dot.WARNING, IssuesMessages.format(IssuesMessages.State_LiveFailed, list), brief);
        };
    }

    /**
     * @return the message above the list, or {@code null}
     */
    BannerModel banner(ViewInput input)
    {
        if (input.notice() != null)
        {
            return input.notice();
        }
        BannerModel connection = input.progress() == null ? connectionBanner(input) : null;
        if (connection != null)
        {
            return connection;
        }
        if (input.live().kind() == LiveStatus.Kind.FAILED && input.snapshot() != null)
        {
            String problem = PagePresenter.sentence(input.live().note());
            String shown = input.listSource() == ListSource.SERVER ? IssuesMessages.Banner_ServerOnly : EMPTY;
            return new BannerModel(IssuesMessages.Banner_LiveFailed, (problem + SPACE + shown).strip(),
                PagePresenter.liveFailure(input.live()));
        }
        return null;
    }

    /** The problem of the connection while there is something to show in spite of it. */
    private BannerModel connectionBanner(ViewInput input)
    {
        ConnectionStatus connection = input.connection();
        String shown = shownWithoutConnection(input);
        String problem = PagePresenter.sentence(connection.problem());
        return switch (connection.kind())
        {
            case UNREACHABLE -> new BannerModel(IssuesMessages.Banner_Unreachable, (problem + SPACE + shown).strip(),
                PagePresenter.failure(connection));
            case DENIED -> new BannerModel(IssuesMessages.Banner_Denied,
                IssuesMessages.Banner_Denied_Text + SPACE + shown, PagePresenter.failure(connection));
            case MISSING -> new BannerModel(IssuesMessages.Banner_Missing,
                IssuesMessages.Page_Missing_Text + SPACE + shown, PagePresenter.failure(connection));
            case NOT_ANALYSED -> new BannerModel(IssuesMessages.Banner_NotAnalysed,
                IssuesMessages.Page_NotAnalysed_Text + SPACE + shown, PagePresenter.failure(connection));
            case FAILED -> new BannerModel(IssuesMessages.Banner_Failed, (problem + SPACE + shown).strip(),
                PagePresenter.failure(connection));
            case NOT_CONFIGURED -> new BannerModel(IssuesMessages.Banner_NotConnected, shown,
                List.of(ViewAction.link(IssuesMessages.Action_Connect, UserCommand.CONNECT)));
            case NOT_BOUND -> new BannerModel(IssuesMessages.Banner_NotBound, shown,
                List.of(ViewAction.link(IssuesMessages.Action_Choose, UserCommand.CHOOSE_SERVER_PROJECT)));
            case PROPOSED -> new BannerModel(IssuesMessages.Page_Proposed,
                IssuesMessages.format(IssuesMessages.Page_Proposed_Text, input.project(),
                    connection.proposedProject()),
                List.of(ViewAction.link(IssuesMessages.Action_Yes, UserCommand.CONFIRM_PROJECT),
                    ViewAction.link(IssuesMessages.Action_ChooseOther, UserCommand.CHOOSE_SERVER_PROJECT)));
            case CONNECTED -> problem.isEmpty() ? null : new BannerModel(IssuesMessages.Banner_OtherProject, problem,
                List.of(ViewAction.link(IssuesMessages.Action_Choose, UserCommand.CHOOSE_SERVER_PROJECT)));
            case WITHOUT_SERVER -> problem.isEmpty() ? null : new BannerModel(IssuesMessages.Banner_CheckFailed,
                problem, List.of(ViewAction.link(IssuesMessages.Action_Retry, UserCommand.CHECK_PROJECT),
                    ViewAction.link(IssuesMessages.Action_Details, UserCommand.SERVER_DETAILS)));
            case STARTING, SEARCHING -> null;
        };
    }

    private String shownWithoutConnection(ViewInput input)
    {
        if (!input.hasList())
        {
            return IssuesMessages.Banner_LiveIssuesOnly;
        }
        String text =
            IssuesMessages.format(IssuesMessages.Banner_ShownFrom, time.at(LoadTime.of(input.snapshot())));
        return input.live().kind() == LiveStatus.Kind.READY ? text + SPACE + IssuesMessages.Banner_LiveOnly : text;
    }

    private static String mostSevere(LayerStatus check)
    {
        return IssuesMessages.format(IssuesMessages.Status_CheckMostSevere, IssuesMessages.grouped(check.loaded()),
            IssuesMessages.grouped(check.serverTotal()));
    }

    /** What is missing in the list, in words; empty when it is complete. */
    static String incomplete(ViewInput input)
    {
        if (!input.hasList())
        {
            return EMPTY;
        }
        LayerStatus baseline = input.snapshot().baseline();
        LayerStatus mergeRequest = input.snapshot().mergeRequest();
        if (input.listSource() == ListSource.CHECK && baseline.completeness() == Completeness.PARTIAL)
        {
            return input.isCheckCut() ? IssuesMessages.Status_CheckLimited + SPACE + mostSevere(baseline)
                : IssuesMessages.Status_CheckLimited;
        }
        if (baseline.completeness() == Completeness.PARTIAL || mergeRequest.completeness() == Completeness.PARTIAL)
        {
            return IssuesMessages.Status_Partial;
        }
        if (input.listSource() == ListSource.CHECK)
        {
            if (baseline.completeness() == Completeness.TRUNCATED)
            {
                return baseline.leftOut() != null ? mostSevere(baseline) : IssuesMessages
                    .format(IssuesMessages.Status_CheckTruncated, baseline.loaded(), baseline.serverTotal());
            }
            int unchecked = input.unchecked().size();
            return unchecked > 0 ? IssuesMessages.format(IssuesMessages.Status_CheckUncovered, unchecked) : EMPTY;
        }
        LayerStatus truncated = baseline.completeness() == Completeness.TRUNCATED ? baseline : mergeRequest;
        return truncated.completeness() == Completeness.TRUNCATED ? IssuesMessages
            .format(IssuesMessages.Status_Truncated, truncated.loaded(), truncated.serverTotal()) : EMPTY;
    }
}
