/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.client.FailureNote;
import ru.jimmo.edt.sonarq.core.live.LiveConfigurations;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.state.Acceptance;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.Layer;
import ru.jimmo.edt.sonarq.core.state.RefreshTicket;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;
import ru.jimmo.edt.sonarq.ui.session.Background.Cancellation;

/**
 * Checks the whole project on this computer when the user works without a server. The result takes the place of the
 * list of a server. Runs only on request, because it takes minutes and gigabytes on a large configuration.
 *
 * <p>There is at most one check at a time: a cancelled one counts as running until its worker has ended.
 *
 * <p>Must be used on the lane of the session.
 */
final class WholeCheck
{
    /** Names the list, so that the result of a later check replaces it. */
    private static final String SOURCE = "whole check"; //$NON-NLS-1$

    private final SessionContext context;

    private final EngineHost engines;

    private final Consumer<Map<Layer, OldTexts>> layers;

    private ListState list = ListState.EMPTY;

    /** The running check, perhaps a cancelled one. */
    private Cancellation running;

    /**
     * @param context the session, not {@code null}
     * @param engines tells whether the engine has to be downloaded first, not {@code null}
     * @param layers gets the texts behind the accepted list, not {@code null}
     */
    WholeCheck(SessionContext context, EngineHost engines, Consumer<Map<Layer, OldTexts>> layers)
    {
        this.context = context;
        this.engines = engines;
        this.layers = layers;
    }

    ListState list()
    {
        return list;
    }

    /**
     * @return whether a check runs, also a cancelled one whose worker has not ended yet
     */
    boolean isRunning()
    {
        return running != null;
    }

    /**
     * Starts the check unless it runs already.
     *
     * @param changed the files that differ from git, or {@code null} when they are not known
     */
    void start(Collection<String> changed)
    {
        if (running != null)
        {
            return;
        }
        RefreshTicket ticket = context.issues().startRefresh(Layer.BASELINE);
        Cancellation started = new Cancellation();
        running = started;
        list = list.loading(0, 0);
        context.stateChanged().run();
        Collection<String> known = changed != null ? changed : List.of();
        Instant requestedAt = Instant.now();
        context.background().run(started, monitor -> check(known, requestedAt, monitor),
            (result, failure) -> finished(started, ticket, result, failure));
    }

    private Result check(Collection<String> changed, Instant requestedAt, Cancellation monitor) throws Exception
    {
        if (!engines.isInstalled(context.host().settings()))
        {
            showInstallation(monitor, true);
        }
        AtomicReference<CheckedTexts> texts = new AtomicReference<>();
        ProjectCheck check = context.host().checkWholeProject(() ->
        {
            showInstallation(monitor, false);
            try
            {
                texts.set(CheckedTexts.start(context.host(), changed, requestedAt, monitor));
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
        }, monitor);
        return new Result(texts.get().end(monitor), check);
    }

    private void showInstallation(Cancellation check, boolean installing)
    {
        context.lane().execute(() ->
        {
            if (running == check && !check.isCanceled())
            {
                list = installing ? list.installing() : list.loading(0, 0);
                context.stateChanged().run();
            }
        });
    }

    /** Stops the running check; the earlier list stays. */
    void cancel()
    {
        if (running != null && !running.isCanceled())
        {
            running.cancel();
            list = list.stopped();
            context.stateChanged().run();
        }
    }

    /** Stops the running check and forgets the list, because the project gets its issues from elsewhere now. */
    void reset()
    {
        cancel();
        list = running != null ? ListState.EMPTY.stopped() : ListState.EMPTY;
    }

    /** Takes note that another branch was checked out, so the list is about other texts. */
    void checkoutChanged()
    {
        cancel();
        if (list.kind() != ListState.Kind.EMPTY)
        {
            list = list.withKind(ListState.Kind.STALE);
        }
    }

    private void finished(Cancellation ended, RefreshTicket ticket, Result result, Exception failure)
    {
        running = null;
        if (ended.isCanceled())
        {
            list = list.idle();
        }
        else if (failure != null)
        {
            Platform.getLog(WholeCheck.class).warn("The check of the whole project failed", failure); //$NON-NLS-1$
            context.issues().failRefresh(ticket);
            list = ListState.finished(ServerLists.kindOf(failure), true, ServerLists.noteOf(failure))
                .withUncovered(list.uncovered());
        }
        else if (context.issues().acceptRefresh(ticket, result.toIssues(context.host().name())) == Acceptance.ACCEPTED)
        {
            list = ListState.finished(null, false, FailureNote.NONE).withUncovered(result.texts().uncovered());
            layers.accept(Map.of(Layer.BASELINE, result.texts()));
        }
        else
        {
            list = list.idle();
        }
        context.stateChanged().run();
    }

    /**
     * The outcome of a check.
     *
     * @param texts the texts it saw
     * @param check what it found
     */
    private record Result(CheckedTexts texts, ProjectCheck check)
    {
        /** Leaves out what was found in modules that changed meanwhile: the lines may be those of another text. */
        ServerIssues toIssues(String project)
        {
            IssueSnapshot found = check.found();
            List<SonarIssue> issues = found.issues().stream()
                .filter(issue -> texts.covers(issue.componentKey().substring(
                    issue.componentKey().startsWith(project + ':') ? project.length() + 1 : 0)))
                .map(Result::withFullRule).toList();
            Completeness completeness = check.limited() ? Completeness.PARTIAL
                : found.truncated() ? Completeness.TRUNCATED : Completeness.COMPLETE;
            // A limited list neither gives way to an unlimited one nor completes it: each stands for itself.
            String source = check.limited() ? SOURCE + ' ' + texts.analysisId() : SOURCE;
            return new ServerIssues(source, texts.analysisId(), null, issues, completeness, Completeness.COMPLETE,
                Map.of(), found.truncated() ? found.serverTotal() : issues.size(), found.loadedAt());
        }

        /** The report names the rules without the repository, the live engine with it. */
        private static SonarIssue withFullRule(SonarIssue issue)
        {
            return issue.ruleKey().indexOf(':') >= 0 ? issue
                : new SonarIssue(issue.key(), LiveConfigurations.RULE_PREFIX + issue.ruleKey(), issue.severity(),
                    issue.type(), issue.componentKey(), issue.message(), issue.line(), issue.lineAnchor(),
                    issue.range(), issue.lineHash());
        }
    }
}
