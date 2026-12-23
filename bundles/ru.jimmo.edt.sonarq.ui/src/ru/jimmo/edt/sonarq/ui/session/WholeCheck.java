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
 * list of a server. Runs only on request, because it takes minutes and gigabytes on a large configuration. For the same
 * reason the last result is kept on the disk and comes back in the next session.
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

    /** To be called after the store got a list, so that both are shown together. */
    private final Runnable issuesReplaced;

    /** Reads and writes the kept result, one after another. */
    private final Background disk;

    private ListState list = ListState.EMPTY;

    /** The running check, perhaps a cancelled one. */
    private Cancellation running;

    /** Whether the project works without a server, so that the kept result is wanted. */
    private boolean inUse;

    /** Whether the store has the result of a check. */
    private boolean hasResult;

    /** The reading of the kept result whose outcome is wanted, or {@code null}. */
    private Cancellation restoring;

    /**
     * @param context the session, not {@code null}
     * @param engines tells whether the engine has to be downloaded first, not {@code null}
     * @param layers gets the texts behind the accepted list, not {@code null}
     * @param issuesReplaced called when the issues changed after the texts were given, not {@code null}
     */
    WholeCheck(SessionContext context, EngineHost engines, Consumer<Map<Layer, OldTexts>> layers,
        Runnable issuesReplaced)
    {
        this.context = context;
        this.engines = engines;
        this.layers = layers;
        this.issuesReplaced = issuesReplaced;
        this.disk = new Background(new SerialLane(context.scheduler(),
            failure -> warn("The kept check of the project cannot be used", failure)), context.lane()); //$NON-NLS-1$
    }

    private static void warn(String message, Throwable failure)
    {
        Platform.getLog(WholeCheck.class).warn(message, failure);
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
     * Brings the result of an earlier session back, unless there is a newer one by then. To be called when the project
     * works without a server, after the store was bound.
     */
    void restore()
    {
        inUse = true;
        if (hasResult || running != null)
        {
            // The end of a check leads back here if it gave nothing.
            return;
        }
        stopRestoring();
        RefreshTicket ticket = context.issues().startRefresh(Layer.BASELINE);
        Cancellation started = new Cancellation();
        restoring = started;
        disk.run(started, monitor -> RestoredCheck.read(context.host(), monitor).orElse(null), (result, failure) ->
        {
            if (restoring != started)
            {
                return;
            }
            restoring = null;
            if (failure != null && !started.isCanceled())
            {
                warn("The kept check of the project cannot be used", failure); //$NON-NLS-1$
            }
            if (result != null)
            {
                restored(ticket, result);
            }
        });
    }

    private void restored(RefreshTicket ticket, RestoredCheck result)
    {
        // The texts come first: some issues are at the places of a text that is an old one now.
        layers.accept(Map.of(Layer.BASELINE, result.texts()));
        if (context.issues().acceptRefresh(ticket, result.issues()) != Acceptance.ACCEPTED)
        {
            layers.accept(Map.of());
            return;
        }
        hasResult = true;
        boolean stale = result.otherCheckout() || list.failure() != null;
        if (stale)
        {
            context.issues().failRefresh(context.issues().startRefresh(Layer.BASELINE));
        }
        list = list.withKind(stale ? ListState.Kind.STALE : ListState.Kind.CACHED)
            .withUncovered(result.texts().uncovered());
        issuesReplaced.run();
        context.stateChanged().run();
    }

    private void stopRestoring()
    {
        if (restoring != null)
        {
            restoring.cancel();
            restoring = null;
        }
    }

    /** Keeps the result for the next session. When nobody can tell later whether it is of use, nothing is kept. */
    private void keep(Result result, ServerIssues issues)
    {
        if (result.conditions() == null)
        {
            discardKept();
            return;
        }
        SessionHost host = context.host();
        onDisk("The result of the check cannot be kept", () -> host.checks().write(host.name(), //$NON-NLS-1$
            host.folder(), result.texts().toStored(result.conditions(), issues)));
    }

    /** Forgets the kept result, for example because the project gets its issues from a server. */
    void discardKept()
    {
        SessionHost host = context.host();
        onDisk("The kept check of the project cannot be deleted", //$NON-NLS-1$
            () -> host.checks().delete(host.name()));
    }

    /** Changes the kept result even if the session ends meanwhile. */
    private void onDisk(String problem, DiskWork work)
    {
        disk.runToEnd(() ->
        {
            try
            {
                work.run();
            }
            catch (IOException e)
            {
                warn(problem, e);
            }
        }, () ->
        {
            // Nobody waits for it.
        });
    }

    /** Stops everything for good. A result that waits to be written is still written. */
    void close()
    {
        cancel();
        stopRestoring();
        disk.close();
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
        stopRestoring();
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
        AtomicReference<CheckConditions> used = new AtomicReference<>();
        CheckConditions before = conditions();
        ProjectCheck check = context.host().checkWholeProject(() ->
        {
            showInstallation(monitor, false);
            // The engine is known only now.
            used.set(conditions());
            try
            {
                texts.set(CheckedTexts.start(context.host(), changed, requestedAt, monitor));
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
        }, monitor);
        CheckConditions conditions = used.get();
        // The settings may have changed during the installation, and nobody knows which of them were used.
        boolean known = before != null && conditions != null && before.rules().equals(conditions.rules())
            && !conditions.engine().isEmpty();
        return new Result(texts.get().end(monitor), check, known ? conditions : null);
    }

    private CheckConditions conditions()
    {
        try
        {
            return context.host().checkConditions();
        }
        catch (IOException e)
        {
            warn("The result of the check will not be kept", e); //$NON-NLS-1$
            return null;
        }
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
        stopRestoring();
        inUse = false;
        hasResult = false;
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
        if (restoring != null)
        {
            // It may have seen the modules of both branches.
            restore();
        }
    }

    private void finished(Cancellation ended, RefreshTicket ticket, Result result, Exception failure)
    {
        running = null;
        ServerIssues issues = result != null ? result.toIssues(context.host().name()) : null;
        if (ended.isCanceled())
        {
            list = list.idle();
        }
        else if (failure != null)
        {
            warn("The check of the whole project failed", failure); //$NON-NLS-1$
            context.issues().failRefresh(ticket);
            list = ListState.finished(ServerLists.kindOf(failure), true, ServerLists.noteOf(failure))
                .withUncovered(list.uncovered());
        }
        else if (context.issues().acceptRefresh(ticket, issues) == Acceptance.ACCEPTED)
        {
            list = ListState.finished(null, false, FailureNote.NONE).withUncovered(result.texts().uncovered());
            layers.accept(Map.of(Layer.BASELINE, result.texts()));
            hasResult = true;
            keep(result, issues);
        }
        else
        {
            list = list.idle();
        }
        if (inUse && !hasResult)
        {
            restore();
        }
        context.stateChanged().run();
    }

    /** Work with the kept result. */
    @FunctionalInterface
    private interface DiskWork
    {
        void run() throws IOException;
    }

    /**
     * The outcome of a check.
     *
     * @param texts the texts it saw
     * @param check what it found
     * @param conditions what else it depends on, {@code null} when that is not known for sure
     */
    private record Result(CheckedTexts texts, ProjectCheck check, CheckConditions conditions)
    {
        /** Leaves out what was found in modules that changed meanwhile: the lines may be those of another text. */
        ServerIssues toIssues(String project)
        {
            IssueSnapshot found = check.found();
            List<SonarIssue> issues = found.issues().stream()
                .filter(issue -> texts.covers(RestoredCheck.pathOf(issue, project)))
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
