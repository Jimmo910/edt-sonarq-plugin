/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.scope.DefaultBranch;
import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.scope.GitLocalChanges;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges.Problem;

/**
 * Asks git which files the user changed. One scan at a time; whatever happens during a scan leads to one more scan.
 * Must be used on the lane of the session.
 */
final class ChangeScan
{
    private final SessionContext context;

    private final Supplier<String> baseBranch;

    private final Consumer<Result> results;

    private final LaneTimer timer;

    private boolean running;

    private boolean again;

    private boolean stopped;

    /**
     * @param context the session, not {@code null}
     * @param baseBranch gives the branch to compare with, empty when it is not known, not {@code null}
     * @param results gets every result, not {@code null}
     */
    ChangeScan(SessionContext context, Supplier<String> baseBranch, Consumer<Result> results)
    {
        this.context = context;
        this.baseBranch = baseBranch;
        this.results = results;
        this.timer = context.timer(this::start);
    }

    /**
     * Scans after a delay. Requests that come meanwhile are served by the same scan.
     *
     * @param delayMillis the delay in milliseconds
     */
    void request(long delayMillis)
    {
        if (!stopped)
        {
            timer.startUnlessRunning(delayMillis);
        }
    }

    /** Stops for good. */
    void stop()
    {
        stopped = true;
        timer.cancel();
    }

    private void start()
    {
        if (running)
        {
            again = true;
            return;
        }
        running = true;
        String base = baseBranch.get();
        Path folder = context.host().folder();
        context.background().run(monitor -> scan(folder, base), this::finished);
    }

    private static Result scan(Path folder, String base)
    {
        // Read first: when the user switches meanwhile, the next look at HEAD notices it.
        Optional<GitHead> head = GitHead.read(folder);
        LocalChanges changes = GitLocalChanges.find(folder, base, Set.of());
        if (changes.problem() == Problem.NO_BASE_BRANCH)
        {
            Optional<String> usual = DefaultBranch.find(folder).filter(name -> !name.equals(base));
            changes = usual.isPresent() ? GitLocalChanges.find(folder, usual.get(), Set.of()) : changes;
        }
        return new Result(head, changes);
    }

    private void finished(Result result, Exception failure)
    {
        running = false;
        if (stopped)
        {
            return;
        }
        if (failure != null)
        {
            Platform.getLog(ChangeScan.class).error(failure.getMessage(), failure);
        }
        else if (!again)
        {
            results.accept(result);
        }
        if (again)
        {
            again = false;
            start();
        }
    }

    /**
     * What git told.
     *
     * @param head what was checked out before the scan, empty when it could not be read
     * @param changes the changes or why they are not known
     */
    record Result(Optional<GitHead> head, LocalChanges changes)
    {
    }
}
