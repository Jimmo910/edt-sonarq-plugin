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
        return new HeaderModel(input.project() != null ? input.project() : EMPTY,
            scope != null ? scope.label() : null, scope != null ? scope.shortLabel() : null, state.dot,
            state.text, state.brief, (state.text + '\n' + hotspots(input)).strip(), input.progress() != null);
    }

    /** What the server did not tell about security hotspots; not a reason for a warning. */
    private static String hotspots(ViewInput input)
    {
        if (!input.hasServerData())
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
            return loading(input.progress());
        }
        if (input.withoutServer())
        {
            return withoutServer(input.live().kind());
        }
        if (input.connection().kind() == ConnectionStatus.Kind.SEARCHING)
        {
            return new State(Dot.BUSY, IssuesMessages.Page_Searching, IssuesMessages.Page_Searching);
        }
        if (!input.hasServerData())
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
        return fresh(input.live().kind(), loaded);
    }

    private State fresh(LiveStatus.Kind live, Instant loaded)
    {
        String at = time.at(loaded);
        String brief = time.brief(loaded);
        return switch (live)
        {
            case OFF -> new State(Dot.GOOD, IssuesMessages.format(IssuesMessages.State_Server, at), brief);
            case READY -> new State(Dot.GOOD, IssuesMessages.format(IssuesMessages.State_Live, at), brief);
            case PREPARING -> new State(Dot.BUSY, IssuesMessages.format(IssuesMessages.State_Preparing, at),
                IssuesMessages.State_PreparingShort);
            case FAILED -> new State(Dot.WARNING, IssuesMessages.format(IssuesMessages.State_LiveFailed, at),
                brief);
        };
    }

    private static State loading(RefreshProgress progress)
    {
        return progress.total() <= 0
            ? new State(Dot.BUSY, IssuesMessages.State_Loading, IssuesMessages.State_Loading)
            : new State(Dot.BUSY,
                IssuesMessages.format(IssuesMessages.State_LoadingOf, progress.loaded(), progress.total()),
                IssuesMessages.format(IssuesMessages.State_LoadingShort, progress.loaded(), progress.total()));
    }

    private static State withoutServer(LiveStatus.Kind live)
    {
        String brief = IssuesMessages.State_WithoutServer;
        return switch (live)
        {
            case READY -> new State(Dot.GOOD, IssuesMessages.State_WithoutServer_Live, brief);
            case PREPARING -> new State(Dot.BUSY, IssuesMessages.State_WithoutServer_Preparing,
                IssuesMessages.State_PreparingShort);
            case FAILED -> new State(Dot.WARNING, brief, brief);
            case OFF -> new State(Dot.NONE, brief, brief);
        };
    }

    /**
     * @return the message above the list, or {@code null}
     */
    BannerModel banner(ViewInput input)
    {
        BannerModel connection = input.progress() == null ? connectionBanner(input) : null;
        if (connection != null)
        {
            return connection;
        }
        if (input.live().kind() == LiveStatus.Kind.FAILED && input.snapshot() != null)
        {
            String problem = PagePresenter.sentence(input.live().problem());
            String shown = input.hasServerData() ? IssuesMessages.Banner_ServerOnly : EMPTY;
            return new BannerModel(IssuesMessages.Banner_LiveFailed, (problem + SPACE + shown).strip(),
                PagePresenter.liveFailure());
        }
        return null;
    }

    /** The problem of the connection while there is something to show in spite of it. */
    private BannerModel connectionBanner(ViewInput input)
    {
        ConnectionStatus connection = input.connection();
        String shown = shownWithoutConnection(input);
        return switch (connection.kind())
        {
            case UNREACHABLE -> new BannerModel(IssuesMessages.Banner_Unreachable, shown,
                PagePresenter.failure(connection));
            case DENIED -> new BannerModel(IssuesMessages.Banner_Denied,
                IssuesMessages.Banner_Denied_Text + SPACE + shown, PagePresenter.failure(connection));
            case NOT_CONFIGURED -> new BannerModel(IssuesMessages.Banner_NotConnected, shown,
                List.of(ViewAction.link(IssuesMessages.Action_Connect, UserCommand.CONNECT)));
            case NOT_BOUND -> new BannerModel(IssuesMessages.Banner_NotBound, shown,
                List.of(ViewAction.link(IssuesMessages.Action_Choose, UserCommand.CHOOSE_SERVER_PROJECT)));
            case PROPOSED -> new BannerModel(IssuesMessages.Page_Proposed,
                IssuesMessages.format(IssuesMessages.Page_Proposed_Text, input.project(),
                    connection.proposedProject()),
                List.of(ViewAction.link(IssuesMessages.Action_Yes, UserCommand.CONFIRM_PROJECT),
                    ViewAction.link(IssuesMessages.Action_ChooseOther, UserCommand.CHOOSE_SERVER_PROJECT)));
            case SEARCHING, CONNECTED, WITHOUT_SERVER -> null;
        };
    }

    private String shownWithoutConnection(ViewInput input)
    {
        if (!input.hasServerData())
        {
            return IssuesMessages.Banner_LiveIssuesOnly;
        }
        String text =
            IssuesMessages.format(IssuesMessages.Banner_ShownFrom, time.at(LoadTime.of(input.snapshot())));
        return input.live().kind() == LiveStatus.Kind.READY ? text + SPACE + IssuesMessages.Banner_LiveOnly : text;
    }

    /** What is missing in the list, in words; empty when it is complete. */
    static String incomplete(ViewInput input)
    {
        if (!input.hasServerData())
        {
            return EMPTY;
        }
        LayerStatus baseline = input.snapshot().baseline();
        LayerStatus mergeRequest = input.snapshot().mergeRequest();
        if (baseline.completeness() == Completeness.PARTIAL || mergeRequest.completeness() == Completeness.PARTIAL)
        {
            return IssuesMessages.Status_Partial;
        }
        LayerStatus truncated = baseline.completeness() == Completeness.TRUNCATED ? baseline : mergeRequest;
        return truncated.completeness() == Completeness.TRUNCATED ? IssuesMessages
            .format(IssuesMessages.Status_Truncated, truncated.loaded(), truncated.serverTotal()) : EMPTY;
    }
}
