/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesListener;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.markers.FileText;
import ru.jimmo.edt.sonarq.ui.markers.UnsavedFiles;
import ru.jimmo.edt.sonarq.ui.session.SessionScheduler;

/**
 * Keeps the problems of one project in EDT's view equal to its issues.
 *
 * <p>Every change leads to the same step: read what this plug-in has in the store, compare it with the issues and
 * write the modules that differ. So the notification about an own write finds nothing to do, and what EDT removed
 * together with its own problems comes back. A module that differs again and again, although its issues are the same,
 * has to wait for a while. When the store has never kept anything after many writes, the projector gives up.
 *
 * <p>Modules with unsaved changes stay as they are until they are saved. While EDT builds or checks the project,
 * nothing is written.
 *
 * <p>All methods may be called from any thread.
 */
public final class ProblemProjector implements ProjectIssuesListener
{
    /** How many problems are written at once, unless a single module has more. */
    static final int BATCH_SIZE = 200;

    /** How long to collect changed issues, in milliseconds. */
    static final long PAUSE = 500;

    /** How long to collect the changes of EDT, in milliseconds. */
    static final long EDT_PAUSE = 2_000;

    /** How long to wait for EDT before asking again, in milliseconds. */
    static final long WAIT = 3_000;

    /** How often the same problems of a module are written within {@link #REPEAT_WINDOW}. */
    static final int MAX_REPEATS = 3;

    /** After how many quiet milliseconds a module may be written again. */
    static final long REPEAT_WINDOW = 60_000;

    /** After how many writes nothing of which was ever seen in the store it is given up. */
    static final int MAX_LOST_WRITES = 9;

    private static final long NEVER = -1;

    private final IProject project;

    private final EdtProblemStore store;

    private final ProblemJournal journal;

    private final SessionScheduler scheduler;

    private final UnsavedFiles unsaved;

    private final Consumer<IFile> savedListener = this::saved;

    private final Consumer<IProject> edtListener = this::changedByEdt;

    /** Guards the fields up to the next comment. */
    private final Object lock = new Object();

    private ProjectIssuesSnapshot snapshot;

    /** The modules whose issues or text changed since the last step. */
    private final Set<String> changed = new HashSet<>();

    private SessionScheduler.Timer timer;

    private long due;

    private volatile boolean closed;

    /** Held during a step; guards the fields below. */
    private final Object step = new Object();

    private boolean listening;

    private boolean failing;

    /** Writes since the last look that found a problem of this plug-in in the store. */
    private int lostWrites;

    private boolean gaveUp;

    private final Map<String, Prepared> prepared = new HashMap<>();

    private final Map<String, Repeats> repeats = new HashMap<>();

    /**
     * @param project the project, not {@code null}
     * @param store the store of EDT, not {@code null}
     * @param journal records the project before the first write, not {@code null}
     * @param scheduler the time and the threads, not {@code null}
     * @param unsaved the modules with unsaved changes, not {@code null}
     */
    ProblemProjector(IProject project, EdtProblemStore store, ProblemJournal journal, SessionScheduler scheduler,
        UnsavedFiles unsaved)
    {
        this.project = project;
        this.store = store;
        this.journal = journal;
        this.scheduler = scheduler;
        this.unsaved = unsaved;
        unsaved.addListener(savedListener);
    }

    @Override
    public void issuesChanged(ProjectIssuesSnapshot newSnapshot, Set<String> changedPaths)
    {
        boolean first;
        synchronized (lock)
        {
            first = snapshot == null;
            snapshot = newSnapshot;
            changed.addAll(changedPaths);
        }
        // Live results come while the user types; the save is what counts then.
        if (first || changedPaths.isEmpty() || !changedPaths.stream().allMatch(this::isUnsaved))
        {
            schedule(PAUSE);
        }
    }

    private boolean isUnsaved(String path)
    {
        return unsaved.contains(project.getFile(IPath.fromPortableString(path)));
    }

    private void saved(IFile file)
    {
        if (project.equals(file.getProject()))
        {
            synchronized (lock)
            {
                changed.add(file.getProjectRelativePath().toString());
            }
            schedule(EDT_PAUSE);
        }
    }

    /**
     * EDT checks an edited module at every pause of the user, which takes our problems away each time. They come back
     * after the save; those of other modules do not wait for it.
     */
    private void changedByEdt(IProject where)
    {
        if (project.equals(where))
        {
            schedule(EDT_PAUSE);
        }
    }

    /** Runs a step after a delay, unless one comes earlier anyway. */
    private void schedule(long delay)
    {
        synchronized (lock)
        {
            long wanted = scheduler.now() + delay;
            if (closed || timer != null && due <= wanted)
            {
                return;
            }
            if (timer != null)
            {
                timer.cancel();
            }
            due = wanted;
            timer = scheduler.schedule(this::run, delay);
        }
    }

    private void run()
    {
        long again;
        synchronized (step)
        {
            ProjectIssuesSnapshot issues;
            synchronized (lock)
            {
                timer = null;
                issues = snapshot;
                changed.forEach(repeats::remove);
                changed.clear();
            }
            if (closed || issues == null || !project.isAccessible())
            {
                return;
            }
            try
            {
                again = update(issues);
                failing = false;
            }
            catch (RuntimeException e)
            {
                if (!failing)
                {
                    failing = true;
                    Platform.getLog(ProblemProjector.class).warn(e.getMessage(), e);
                }
                again = WAIT * 10;
            }
        }
        if (again != NEVER)
        {
            schedule(again);
        }
    }

    /**
     * @return when to try again, in milliseconds, or {@link #NEVER} when everything is done
     */
    private long update(ProjectIssuesSnapshot issues)
    {
        EdtProblemStore.State state = store.state(project);
        if (state != EdtProblemStore.State.READY)
        {
            return state == EdtProblemStore.State.UNSUPPORTED ? NEVER : WAIT;
        }
        if (!listening)
        {
            store.addListener(edtListener);
            listening = true;
        }
        Map<String, List<EdtProblem>> present = store.read(project);
        if (!present.isEmpty())
        {
            lostWrites = 0;
        }
        else if (lostWrites >= MAX_LOST_WRITES)
        {
            giveUp();
            return NEVER;
        }
        Set<String> paths = new HashSet<>(issues.files().keySet());
        paths.addAll(present.keySet());
        prepared.keySet().retainAll(paths);
        Map<String, List<EdtProblem>> batch = new LinkedHashMap<>();
        long again = NEVER;
        long throttled = NEVER;
        int size = 0;
        for (String path : paths)
        {
            List<EdtProblem> wanted = wanted(path, issues.files().get(path));
            if (wanted == null || wanted.equals(present.getOrDefault(path, List.of())))
            {
                continue;
            }
            long pause = pauseOf(path);
            if (pause > 0)
            {
                throttled = throttled == NEVER ? pause : Math.min(throttled, pause);
                continue;
            }
            batch.put(path, wanted);
            size += Math.max(1, wanted.size());
            if (size >= BATCH_SIZE)
            {
                long next = write(batch, issues);
                if (next == WAIT)
                {
                    return WAIT;
                }
                again = Math.max(again, next);
                batch.clear();
                size = 0;
            }
        }
        if (!batch.isEmpty())
        {
            again = Math.max(again, write(batch, issues));
        }
        return again != NEVER ? again : throttled;
    }

    /** Ends the work with a store that keeps nothing, until the project or the setting is opened again. */
    private void giveUp()
    {
        if (!gaveUp)
        {
            gaveUp = true;
            Platform.getLog(ProblemProjector.class).warn(
                "EDT does not keep the issues written for its Configuration Problems view: " //$NON-NLS-1$
                    + project.getName());
        }
    }

    /**
     * Takes modules out of a batch whose issues or text changed while the others were prepared.
     *
     * @return whether another step has to write some of them; an edited module waits for its save
     */
    private boolean dropOutdated(Map<String, List<EdtProblem>> batch, ProjectIssuesSnapshot issues)
    {
        ProjectIssuesSnapshot newest;
        synchronized (lock)
        {
            newest = snapshot;
        }
        boolean again = false;
        for (String path : List.copyOf(batch.keySet()))
        {
            boolean edited = isUnsaved(path);
            if (edited || newest.files().get(path) != issues.files().get(path) || !hasPreparedText(path, batch))
            {
                batch.remove(path);
                again |= !edited;
            }
        }
        return again;
    }

    /** Tells whether the saved text is still the one the problems were made for. No problems fit every text. */
    private boolean hasPreparedText(String path, Map<String, List<EdtProblem>> batch)
    {
        Prepared known = prepared.get(path);
        return batch.get(path).isEmpty() || known != null
            && known.stamp() == project.getFile(IPath.fromPortableString(path)).getModificationStamp();
    }

    /**
     * @return the problems a module has to have, or {@code null} to leave the present ones
     */
    private List<EdtProblem> wanted(String path, FileIssues issues)
    {
        IFile file = project.getFile(IPath.fromPortableString(path));
        if (unsaved.contains(file))
        {
            return null;
        }
        if (issues == null || !file.exists() || !ProblemList.needsText(issues))
        {
            return List.of();
        }
        Prepared known = prepared.get(path);
        if (known == null || known.issues() != issues || known.stamp() != file.getModificationStamp())
        {
            FileText text = FileText.read(file);
            if (text == null)
            {
                return null;
            }
            known = new Prepared(issues, text.stamp(), ProblemList.of(issues, text.text()));
            prepared.put(path, known);
        }
        return known.problems();
    }

    /**
     * @return how long a module has to wait, because the same problems were written too often, in milliseconds
     */
    private long pauseOf(String path)
    {
        Repeats before = repeats.get(path);
        return before == null || before.count() < MAX_REPEATS ? 0
            : before.last() + REPEAT_WINDOW - scheduler.now();
    }

    private void countWrite(String path)
    {
        long now = scheduler.now();
        Repeats before = repeats.get(path);
        boolean repeated = before != null && now - before.last() < REPEAT_WINDOW;
        repeats.put(path, new Repeats(repeated ? before.count() + 1 : 1, now));
    }

    /**
     * @return {@link #WAIT} when EDT has begun to work or the projector was closed, and nothing was written;
     *     {@link #PAUSE} when some modules have to be prepared again; otherwise {@link #NEVER}
     */
    private long write(Map<String, List<EdtProblem>> batch, ProjectIssuesSnapshot issues)
    {
        if (closed || store.state(project) != EdtProblemStore.State.READY)
        {
            return WAIT;
        }
        journal.add(project);
        boolean outdated = dropOutdated(batch, issues);
        if (!batch.isEmpty())
        {
            store.write(project, Map.copyOf(batch));
            batch.keySet().forEach(this::countWrite);
            if (batch.values().stream().anyMatch(problems -> !problems.isEmpty()))
            {
                lostWrites++;
            }
        }
        return outdated ? PAUSE : NEVER;
    }

    /** Ends the work. A running step stops before its next write. */
    void close()
    {
        synchronized (lock)
        {
            closed = true;
            if (timer != null)
            {
                timer.cancel();
                timer = null;
            }
        }
        unsaved.removeListener(savedListener);
    }

    /** Removes everything a closed projector has written, after its last step. */
    void remove()
    {
        synchronized (step)
        {
            if (listening)
            {
                listening = false;
                try
                {
                    store.removeListener(edtListener);
                }
                catch (RuntimeException e)
                {
                    // EDT is ending, and its listeners with it.
                    Platform.getLog(ProblemProjector.class).info(e.getMessage(), e);
                }
            }
            EdtProblems.removeFrom(project, store, journal);
        }
    }

    /**
     * The problems of a module.
     *
     * @param issues the issues they show
     * @param stamp the modification stamp of the text
     * @param problems the problems
     */
    private record Prepared(FileIssues issues, long stamp, List<EdtProblem> problems)
    {
    }

    /**
     * How often a module was written.
     *
     * @param count the number of writes in a row
     * @param last the time of the last one
     */
    private record Repeats(int count, long last)
    {
    }
}
