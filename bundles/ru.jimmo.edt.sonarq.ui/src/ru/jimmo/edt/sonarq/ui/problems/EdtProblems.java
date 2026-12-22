/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchListener;
import org.eclipse.ui.PlatformUI;

import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.markers.UnsavedFiles;
import ru.jimmo.edt.sonarq.ui.session.SessionScheduler;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;

/**
 * Shows issues in EDT's own view "Configuration Problems", if the user switched that on. While it is off, nothing of
 * EDT is loaded, asked or listened to, except to remove what an earlier session has left.
 *
 * <p>All methods may be called from any thread.
 */
public final class EdtProblems
{
    /** How long to wait at the end of EDT until everything is removed. */
    private static final Duration EXIT_BUDGET = Duration.ofSeconds(2);

    /** How long to wait until EDT has opened a project with leftovers, in milliseconds. */
    static final long CLEANUP_PAUSE = 10_000;

    /** How often to look whether it has. */
    static final int CLEANUP_TRIES = 60;

    private static final String JOURNAL = "edtProblems"; //$NON-NLS-1$

    private final BooleanSupplier switchedOn;

    private final SafeStore store;

    private final ProblemJournal journal;

    private final SessionScheduler scheduler;

    private final UnsavedFiles unsaved;

    /** Guarded by {@code this}, as the listener. */
    private final Map<IProject, ProblemProjector> projectors = new HashMap<>();

    /** Notices the end of EDT; {@code null} while nothing is shown. */
    private IWorkbenchListener exitListener;

    /**
     * Uses the setting and the running EDT.
     *
     * @param scheduler the time and the threads, not {@code null}
     */
    public EdtProblems(SessionScheduler scheduler)
    {
        this(() -> Platform.getPreferencesService().getBoolean(SonarqPlugin.PLUGIN_ID,
            PreferenceConstants.PREF_SHOW_IN_EDT_PROBLEMS, false, null), SafeStore.ofEdt(),
            new ProblemJournal(InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID + '/' + JOURNAL)), scheduler,
            UnsavedFiles.getInstance());
    }

    /**
     * @param switchedOn whether the user wants it, not {@code null}
     * @param store the store of EDT, not {@code null}
     * @param journal the projects with problems, not {@code null}
     * @param scheduler the time and the threads, not {@code null}
     * @param unsaved the modules with unsaved changes, not {@code null}
     */
    EdtProblems(BooleanSupplier switchedOn, SafeStore store, ProblemJournal journal, SessionScheduler scheduler,
        UnsavedFiles unsaved)
    {
        this.switchedOn = switchedOn;
        this.store = store;
        this.journal = journal;
        this.scheduler = scheduler;
        this.unsaved = unsaved;
    }

    /**
     * Tells whether this version of EDT can show issues in its view. For the settings page: loads classes of EDT.
     *
     * @return {@code false} when the setting has no effect
     */
    public static boolean isSupported()
    {
        return SafeStore.ofEdt().isSupported();
    }

    /**
     * @return whether the user switched it on and EDT supports it
     */
    public boolean isWanted()
    {
        return switchedOn.getAsBoolean() && store.isSupported();
    }

    /**
     * Begins to show the issues of a project.
     *
     * @param project the project, not {@code null}
     * @return gets the issues, never {@code null}. {@link #close} ends it
     */
    public synchronized ProblemProjector open(IProject project)
    {
        if (exitListener == null && PlatformUI.isWorkbenchRunning())
        {
            exitListener = new ExitListener();
            PlatformUI.getWorkbench().addWorkbenchListener(exitListener);
        }
        return projectors.computeIfAbsent(project,
            opened -> new ProblemProjector(opened, store, journal, scheduler, unsaved));
    }

    /**
     * Stops showing the issues of a project and removes them in the background.
     *
     * @param project the project, not {@code null}
     */
    public void close(IProject project)
    {
        ProblemProjector projector;
        synchronized (this)
        {
            projector = projectors.remove(project);
            if (projectors.isEmpty() && exitListener != null)
            {
                PlatformUI.getWorkbench().removeWorkbenchListener(exitListener);
                exitListener = null;
            }
        }
        if (projector != null)
        {
            projector.close();
            scheduler.execute(projector::remove);
        }
    }

    /** Removes what is left in projects whose issues are not shown, for example after a crash. */
    public void cleanUp()
    {
        for (String name : journal.projects())
        {
            IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject(name);
            if (!project.exists())
            {
                journal.remove(name);
            }
            else
            {
                cleanUp(project, CLEANUP_TRIES);
            }
        }
    }

    private void cleanUp(IProject project, int tries)
    {
        if (project.isAccessible() && !isOpen(project) && store.isSupported()
            && !removeFrom(project, store, journal) && tries > 0)
        {
            scheduler.schedule(() -> cleanUp(project, tries - 1), CLEANUP_PAUSE);
        }
    }

    private synchronized boolean isOpen(IProject project)
    {
        return projectors.containsKey(project);
    }

    /**
     * Removes the problems of this plug-in from a project, if there can be any.
     *
     * @return {@code false} when EDT cannot do it now; the project stays in the journal then
     */
    static boolean removeFrom(IProject project, EdtProblemStore store, ProblemJournal journal)
    {
        if (!journal.contains(project))
        {
            return true;
        }
        try
        {
            EdtProblemStore.State state = store.state(project);
            if (state != EdtProblemStore.State.READY && state != EdtProblemStore.State.BUSY)
            {
                return false;
            }
            store.removeAll(project);
            journal.remove(project.getName());
            return true;
        }
        catch (RuntimeException e)
        {
            // EDT is starting or closing the project.
            Platform.getLog(EdtProblems.class).info(e.getMessage(), e);
            return false;
        }
    }

    /**
     * Stops everything and waits until it is removed.
     *
     * @param budget the longest time to wait, not {@code null}
     */
    void closeAll(Duration budget)
    {
        List<ProblemProjector> open;
        synchronized (this)
        {
            open = List.copyOf(projectors.values());
            projectors.clear();
            exitListener = null;
        }
        open.forEach(ProblemProjector::close);
        CompletableFuture<?>[] removals = open.stream()
            .map(projector -> CompletableFuture.runAsync(projector::remove, scheduler))
            .toArray(CompletableFuture[]::new);
        try
        {
            CompletableFuture.allOf(removals).get(budget.toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
        catch (ExecutionException | TimeoutException e)
        {
            // The next start removes the rest.
            Platform.getLog(EdtProblems.class).info("The issues were not removed in time", e); //$NON-NLS-1$
        }
    }

    /** Removes everything after the windows are closed, while the services of EDT still work. */
    private final class ExitListener implements IWorkbenchListener
    {
        @Override
        public boolean preShutdown(IWorkbench workbench, boolean forced)
        {
            return true;
        }

        @Override
        public void postShutdown(IWorkbench workbench)
        {
            closeAll(EXIT_BUDGET);
        }
    }
}
