/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.scope.DefaultBranch;
import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.scope.GitInputs;
import ru.jimmo.edt.sonarq.core.scope.GitLocalChanges;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges.Problem;

/**
 * Asks git which files the user changed. One scan at a time; whatever happens during a scan leads to one more scan.
 *
 * <p>Files saved during a scan do not make its result useless: it is told together with them, and the next scan comes
 * after a pause. Only when HEAD, the base branch or the index changed meanwhile, the result is dropped.
 *
 * <p>Must be used on the lane of the session.
 */
final class ChangeScan
{
    /** How long to collect saved files before git is asked, in milliseconds. */
    static final long SAVE_PAUSE = 1_000;

    /** The shortest time between the end of a scan and the next one because of saved files, in milliseconds. */
    static final long PERIOD = 3_000;

    private final SessionContext context;

    private final Supplier<String> baseBranch;

    private final Consumer<Result> results;

    private final LaneTimer timer;

    private boolean running;

    /** What was compared with last, or is being compared with. */
    private String usedBase;

    /** Whether the running scan compares with something else than what is checked out now. */
    private boolean outdated;

    /** Whether another scan was asked for during the running one. */
    private boolean again;

    /** The files saved during the running scan. */
    private final Set<String> saved = new HashSet<>();

    /** The time before which saved files lead to no scan. */
    private long pauseUntil;

    private boolean stopped;

    /**
     * @param context the session, not {@code null}
     * @param baseBranch gives the branch to compare with, empty when it is not known, not {@code null}
     * @param results gets every valid result, not {@code null}
     */
    ChangeScan(SessionContext context, Supplier<String> baseBranch, Consumer<Result> results)
    {
        this.context = context;
        this.baseBranch = baseBranch;
        this.results = results;
        this.timer = context.timer(this::start);
        this.pauseUntil = context.scheduler().now();
    }

    /**
     * Scans after a pause, because files were written, created or deleted.
     *
     * @param paths their project-relative paths, not {@code null}
     */
    void filesChanged(Collection<String> paths)
    {
        if (running)
        {
            saved.addAll(paths);
        }
        else
        {
            scanLater();
        }
    }

    /** Scans at once, or right after the running scan. */
    void request()
    {
        if (running)
        {
            again = true;
        }
        else if (!stopped)
        {
            timer.restart(0);
        }
    }

    /** Scans at once, because something else was checked out or committed. The result of a running scan is dropped. */
    void comparisonChanged()
    {
        outdated = running;
        request();
    }

    /** Stops for good. */
    void stop()
    {
        stopped = true;
        timer.cancel();
    }

    private void scanLater()
    {
        if (!stopped)
        {
            timer.startUnlessRunning(Math.max(SAVE_PAUSE, pauseUntil - context.scheduler().now()));
        }
    }

    private void start()
    {
        running = true;
        outdated = false;
        again = false;
        saved.clear();
        String base = baseBranch.get();
        usedBase = base;
        Path folder = context.host().folder();
        context.background().run(monitor -> scan(folder, base), this::finished);
    }

    private static Scanned scan(Path folder, String base)
    {
        // Read first: when the user switches meanwhile, the next look at HEAD notices it.
        GitInputs inputs = GitInputs.read(folder, base);
        LocalChanges changes = GitLocalChanges.find(folder, base, Set.of());
        if (changes.problem() == Problem.NO_BASE_BRANCH)
        {
            Optional<String> usual = DefaultBranch.find(folder).filter(name -> !name.equals(base));
            changes = usual.isPresent() ? GitLocalChanges.find(folder, usual.get(), Set.of()) : changes;
        }
        return new Scanned(inputs.head(), changes, inputs.isUnchanged());
    }

    private void finished(Scanned scanned, Exception failure)
    {
        running = false;
        pauseUntil = context.scheduler().now() + PERIOD;
        if (stopped)
        {
            return;
        }
        boolean repeat = again || outdated || !usedBase.equals(baseBranch.get());
        boolean later = !saved.isEmpty();
        if (failure != null)
        {
            Platform.getLog(ChangeScan.class).error(failure.getMessage(), failure);
        }
        else if (!scanned.steady())
        {
            // A checkout may go on for a while, so the next attempt is not made at once.
            later = true;
        }
        else if (!outdated && usedBase.equals(baseBranch.get()))
        {
            results.accept(new Result(scanned.head(), scanned.changes(), Set.copyOf(saved)));
        }
        if (repeat)
        {
            request();
        }
        else if (later)
        {
            scanLater();
        }
    }

    /**
     * What git told.
     *
     * @param head what was checked out before the scan, empty when it could not be read
     * @param changes the changes or why they are not known
     * @param saved the files written, created or deleted since the scan began; it may have seen them or not
     */
    record Result(Optional<GitHead> head, LocalChanges changes, Set<String> saved)
    {
    }

    /**
     * What one scan found out in the background.
     *
     * @param head what was checked out before the scan, empty when it could not be read
     * @param changes the changes or why they are not known
     * @param steady whether HEAD, the base branch and the index are the same as before the scan
     */
    private record Scanned(Optional<GitHead> head, LocalChanges changes, boolean steady)
    {
    }
}
