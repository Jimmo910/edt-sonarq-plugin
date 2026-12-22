/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.ui.settings.BindingResolution;

/**
 * Finds the SonarQube project of the workspace project, or binds it to the one the user chose. One thing at a time, the
 * last one wins. Must be used on the lane of the session.
 */
final class BindingSearch
{
    private static final long FIRST_RETRY = 60_000;

    private static final long LONGEST_RETRY = 30 * 60_000L;

    private final SessionContext context;

    private final Supplier<String> server;

    private final Consumer<BindingState> results;

    private final Backoff backoff = new Backoff(FIRST_RETRY, LONGEST_RETRY);

    private final LaneTimer retry;

    private Background.Cancellation running;

    /**
     * @param context the session, not {@code null}
     * @param server gives the address of the server the session knows, {@code null} for none; not {@code null}
     * @param results gets every outcome: {@link BindingState.Kind#BOUND}, {@link BindingState.Kind#PROPOSED} or
     *     {@link BindingState.Kind#NONE}, the last one also with a failure. Not {@code null}
     */
    BindingSearch(SessionContext context, Supplier<String> server, Consumer<BindingState> results)
    {
        this.context = context;
        this.server = server;
        this.results = results;
        this.retry = context.timer(this::search);
    }

    /** Searches the server; after a failure that may pass by itself it is repeated with growing pauses. */
    void search()
    {
        String serverUrl = server.get();
        start(monitor ->
        {
            BindingResolution found = context.host().server().findBinding(connection(serverUrl), monitor);
            return found.binding().isConfigured() ? BindingState.bound(found.binding())
                : BindingState.proposed(found.proposal());
        }, BindingState.SEARCHING, true);
    }

    /**
     * Binds to a project the user chose.
     *
     * @param projectKey the key of the SonarQube project, not {@code null}
     * @param pathPrefix the verified prefix, or {@code null} to find it out
     * @param before the state to return to after a failure, not {@code null}
     */
    void bind(String projectKey, String pathPrefix, BindingState before)
    {
        String serverUrl = server.get();
        start(monitor -> BindingState.bound(
            context.host().server().bind(connection(serverUrl), projectKey, pathPrefix, monitor)), before, false);
    }

    /** Stops the search. */
    void cancel()
    {
        retry.cancel();
        if (running != null)
        {
            running.cancel();
            running = null;
        }
    }

    private void start(Background.Work<BindingState> work, BindingState before, boolean repeat)
    {
        cancel();
        Background.Cancellation started = new Background.Cancellation();
        running = started;
        context.background().run(started, work, (state, failure) ->
        {
            if (running != started)
            {
                return;
            }
            running = null;
            if (failure == null)
            {
                backoff.succeeded();
                results.accept(state);
                return;
            }
            FailureKind kind = FailureKind.OTHER;
            if (failure instanceof SonarServerException server)
            {
                kind = server.getKind();
            }
            else
            {
                Platform.getLog(BindingSearch.class).error(failure.getMessage(), failure);
            }
            if (repeat && ServerLists.mayPass(kind))
            {
                retry.restart(backoff.failed());
            }
            results.accept(before.failed(kind, ServerLists.noteOf(failure).subject()));
        });
    }

    /** The settings may name another server already; a project found there would be taken for one of this server. */
    private SonarConnection connection(String serverUrl) throws SonarServerException
    {
        return context.host().server().connection().filter(found -> found.baseUrl().equals(serverUrl)).orElseThrow(
            () -> new SonarServerException(FailureKind.INVALID_URL, "No server address", null)); //$NON-NLS-1$
    }
}
