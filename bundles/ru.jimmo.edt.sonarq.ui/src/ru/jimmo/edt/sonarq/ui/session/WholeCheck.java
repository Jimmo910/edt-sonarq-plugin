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
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.client.FailureNote;
import ru.jimmo.edt.sonarq.core.live.LiveConfigurations;
import ru.jimmo.edt.sonarq.core.localanalysis.CheckStage;
import ru.jimmo.edt.sonarq.core.localanalysis.EngineProgress;
import ru.jimmo.edt.sonarq.core.localanalysis.StageEstimate;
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
    /** Names the lists of the checks, see {@link Result#toIssues}. */
    private static final String SOURCE = "whole check"; //$NON-NLS-1$

    private final SessionContext context;

    private final EngineHost engines;

    private final Consumer<Map<Layer, OldTexts>> layers;

    /** To be called after the store got a list, so that both are shown together. */
    private final Runnable issuesReplaced;

    private final Supplier<Set<String>> openModules;

    /** Reads and writes the kept result, one after another, also with an earlier session of the project. */
    private final Background disk;

    private ListState list = ListState.EMPTY;

    /** The running check, perhaps a cancelled one. */
    private Cancellation running;

    /** Whether the running check has ended and its result waits for {@link #restoring}. */
    private boolean waiting;

    /** The texts behind the result the store has, {@code null} when it has none. */
    private CheckedTexts texts;

    /** The reading of the kept result, or the comparison after a checkout, whose outcome is wanted, or {@code null}. */
    private Cancellation restoring;

    /**
     * @param context the session, not {@code null}
     * @param engines tells whether the engine has to be downloaded first, not {@code null}
     * @param layers gets the texts behind the accepted list, not {@code null}
     * @param issuesReplaced called when the issues changed after the texts were given, not {@code null}
     * @param openModules gives the paths of the modules open in editors, not {@code null}
     */
    WholeCheck(SessionContext context, EngineHost engines, Consumer<Map<Layer, OldTexts>> layers,
        Runnable issuesReplaced, Supplier<Set<String>> openModules)
    {
        this.context = context;
        this.engines = engines;
        this.layers = layers;
        this.issuesReplaced = issuesReplaced;
        this.openModules = openModules;
        this.disk = new Background(context.host().checks().laneOf(context.host().name(), context.scheduler()),
            context.lane());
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
     * Brings the result of an earlier session back. To be called when the project works without a server, after the
     * store was bound. A check may run meanwhile: its result comes later and replaces this one.
     */
    void restore()
    {
        Set<String> open = openModules.get();
        prove(monitor -> RestoredCheck.read(context.host(), open, monitor).orElse(null), this::restored);
    }

    /** Finds out which modules the shown result still covers after a checkout. */
    private void compareAgain()
    {
        Set<String> open = openModules.get();
        Set<String> withIssues = context.issues().issuePaths(Layer.BASELINE);
        CheckedTexts known = texts;
        prove(monitor -> known.compareWithPresent(withIssues, open, List.of(), monitor), this::compared);
    }

    /** Runs such work instead of the one before it. */
    private <T> void prove(Background.Work<T> work, Consumer<T> proved)
    {
        stopRestoring();
        Cancellation started = new Cancellation();
        restoring = started;
        disk.run(started, work, (result, failure) ->
        {
            if (restoring != started)
            {
                return;
            }
            restoring = null;
            if (failure != null && !started.isCanceled())
            {
                warn("The modules cannot be compared with those of the check", failure); //$NON-NLS-1$
            }
            if (result != null)
            {
                proved.accept(result);
            }
        });
    }

    private void restored(RestoredCheck result)
    {
        // The texts come first: some issues are at the places of a text that is an old one now.
        layers.accept(Map.of(Layer.BASELINE, result.texts()));
        RefreshTicket ticket = context.issues().startRefresh(Layer.BASELINE);
        if (context.issues().acceptRefresh(ticket, result.issues()) != Acceptance.ACCEPTED)
        {
            layers.accept(Map.of());
            return;
        }
        texts = result.texts();
        boolean stale = result.otherCheckout() || list.kind() == ListState.Kind.STALE;
        if (stale)
        {
            context.issues().failRefresh(context.issues().startRefresh(Layer.BASELINE));
        }
        list = list.withKind(stale ? ListState.Kind.STALE : ListState.Kind.CACHED).withUncovered(texts.unchecked());
        issuesReplaced.run();
        context.stateChanged().run();
    }

    private void compared(CheckedTexts result)
    {
        texts = result;
        layers.accept(Map.of(Layer.BASELINE, result));
        context.issues().retain(Layer.BASELINE, result::knows);
        list = list.withUncovered(result.unchecked());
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
        CheckConditions conditions = result.check().conditions();
        if (conditions == null)
        {
            discardKept();
            return;
        }
        SessionHost host = context.host();
        onDisk("The result of the check cannot be kept, nor is the earlier one", //$NON-NLS-1$
            () -> host.checks().write(host.name(), host.folder(), result.texts().toStored(conditions, issues)));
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
        StageEstimate estimate = new StageEstimate();
        CheckMonitor started =
            new CheckMonitor(context, (check, progress) -> showProgress(check, estimate, progress));
        running = started;
        list = list.loading(0, 0);
        context.stateChanged().run();
        Collection<String> known = changed != null ? changed : List.of();
        Instant requestedAt = Instant.now();
        context.background().run(started, monitor -> check(known, requestedAt, monitor),
            (result, failure) -> ended(started, result, failure));
    }

    private void ended(Cancellation ended, Result result, Exception failure)
    {
        if (restoring == null || failure != null || ended.isCanceled())
        {
            finished(ended, result, failure);
            return;
        }
        // The kept result comes first, otherwise it would replace the new one.
        waiting = true;
        disk.runToEnd(() ->
        {
            // Only the order matters.
        }, () ->
        {
            if (running == ended)
            {
                finished(ended, result, null);
            }
        });
    }

    private Result check(Collection<String> changed, Instant requestedAt, Cancellation monitor) throws Exception
    {
        if (!engines.isInstalled(context.host().settings()))
        {
            showInstallation(monitor, true);
        }
        AtomicReference<CheckedTexts> seen = new AtomicReference<>();
        ProjectCheck check = context.host().checkWholeProject(() ->
        {
            showInstallation(monitor, false);
            try
            {
                seen.set(CheckedTexts.start(context.host(), changed, requestedAt, monitor));
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
        }, monitor);
        return new Result(seen.get().end(monitor), check);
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

    /** Shows how far the engine is. */
    private void showProgress(CheckMonitor check, StageEstimate estimate, EngineProgress progress)
    {
        if (running == check && !check.isCanceled())
        {
            CheckStage stage = estimate.next(progress);
            // The rest takes a time nobody knows, so there are no numbers for it.
            list = stage.kind() == CheckStage.Kind.LISTING ? list.checking(0, 0, stage)
                : list.checking(progress.done(), progress.total(), stage);
            context.stateChanged().run();
        }
    }

    /** Stops the running check; the earlier list stays. */
    void cancel()
    {
        if (running != null && !running.isCanceled())
        {
            running.cancel();
            list = list.stopped();
            if (waiting)
            {
                finished(running, null, null);
            }
            context.stateChanged().run();
        }
    }

    /** Stops the running check and forgets the list, because the project gets its issues from elsewhere now. */
    void reset()
    {
        cancel();
        stopRestoring();
        texts = null;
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
        // The modules are other ones now, so the places of the issues have to be proved again.
        if (texts != null)
        {
            compareAgain();
        }
        else if (restoring != null)
        {
            restore();
        }
    }

    private void finished(Cancellation ended, Result result, Exception failure)
    {
        running = null;
        waiting = false;
        ServerIssues issues = result != null ? result.toIssues(context.host().name()) : null;
        if (ended.isCanceled())
        {
            list = list.idle();
        }
        else if (failure != null)
        {
            warn("The check of the whole project failed", failure); //$NON-NLS-1$
            context.issues().failRefresh(context.issues().startRefresh(Layer.BASELINE));
            list = ListState.finished(ServerLists.kindOf(failure), true, ServerLists.noteOf(failure))
                .withUncovered(list.uncovered());
        }
        else if (context.issues().acceptRefresh(context.issues().startRefresh(Layer.BASELINE),
            issues) == Acceptance.ACCEPTED)
        {
            list = ListState.finished(null, false, FailureNote.NONE).withUncovered(result.texts().uncovered());
            layers.accept(Map.of(Layer.BASELINE, result.texts()));
            texts = result.texts();
            keep(result, issues);
        }
        else
        {
            list = list.idle();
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
     */
    private record Result(CheckedTexts texts, ProjectCheck check)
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
            // A check always sees the whole project, also when only its most severe issues are kept. So unlike a list
            // a server cut off it never competes with the one before it nor completes it: a source of its own.
            String source = SOURCE + ' ' + texts.analysisId();
            return new ServerIssues(source, texts.analysisId(), null, issues, completeness, Completeness.COMPLETE,
                Map.of(), found.truncated() ? found.serverTotal() : issues.size(), found.loadedAt(), found.leftOut());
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
