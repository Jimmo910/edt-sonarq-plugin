/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.time.Instant;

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
        if (!input.hasServerData())
        {
            return new State(Dot.NONE, IssuesMessages.State_NotLoaded, IssuesMessages.State_NotLoaded);
        }
        Instant loaded = LoadTime.of(input.snapshot());
        String from = IssuesMessages.format(IssuesMessages.State_From, time.from(loaded));
        if (isFailed(input.connection()))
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
        ConnectionStatus connection = input.connection();
        if (isFailed(connection) && input.hasServerData() && input.progress() == null)
        {
            boolean denied = connection.kind() == ConnectionStatus.Kind.DENIED;
            String text = IssuesMessages.format(IssuesMessages.Banner_ShownFrom,
                time.at(LoadTime.of(input.snapshot())));
            if (input.live().kind() == LiveStatus.Kind.READY)
            {
                text += SPACE + IssuesMessages.Banner_LiveOnly;
            }
            return new BannerModel(denied ? IssuesMessages.Banner_Denied : IssuesMessages.Banner_Unreachable,
                denied ? IssuesMessages.Banner_Denied_Text + SPACE + text : text, PagePresenter.failure(connection));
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

    static boolean isFailed(ConnectionStatus connection)
    {
        return connection.kind() == ConnectionStatus.Kind.UNREACHABLE
            || connection.kind() == ConnectionStatus.Kind.DENIED;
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
