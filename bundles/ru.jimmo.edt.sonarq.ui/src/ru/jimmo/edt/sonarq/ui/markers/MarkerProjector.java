/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.IResourceChangeListener;
import org.eclipse.core.resources.IResourceDelta;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.IJobFunction;
import org.eclipse.core.runtime.jobs.ISchedulingRule;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.MultiRule;
import org.eclipse.core.runtime.preferences.IEclipsePreferences.IPreferenceChangeListener;
import org.eclipse.core.runtime.preferences.InstanceScope;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesListener;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.resources.WorkspaceFiles;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;

/**
 * Keeps the markers of one project equal to its issues.
 *
 * <p>Markers describe saved files. An issue state that belongs to another text, that is to unsaved changes, waits
 * until the file is saved; the markers stay as they are until then. The same goes for a file with unsaved changes in
 * an editor, which would show new markers at the wrong place, and for one that cannot be read. Only the markers of
 * issues that are gone are removed from an edited file at once.
 *
 * <p>Changes are collected and written by a background job, several files in one workspace operation. The job has
 * no scheduling rule: files are read and compared without one, each operation locks only the files it changes, and
 * files whose markers are right already are not touched at all.
 *
 * <p>All methods may be called from any thread.
 */
public final class MarkerProjector implements ProjectIssuesListener
{
    /** How many markers one workspace operation writes, unless a single file has more. */
    static final int BATCH_SIZE = 250;

    /** How long to collect changes, in milliseconds. */
    private static final long DELAY = 200;

    /** How many times longer to wait before a file that could not be read or written is tried again. */
    private static final int RETRY_FACTOR = 10;

    /** How often a file is tried again before it waits for a change. */
    private static final int MAX_RETRIES = 5;

    private final IProject project;

    private final BooleanSupplier enabled;

    private final long delay;

    private final UnsavedFiles unsaved;

    private final Job job;

    private final Job retryJob;

    private final Consumer<IFile> savedListener = this::saved;

    private final IResourceChangeListener resourceListener = this::resourcesChanged;

    private final IPreferenceChangeListener preferenceListener = event ->
    {
        if (PreferenceConstants.PREF_SHOW_MARKERS.equals(event.getKey()))
        {
            refresh();
        }
    };

    private final List<Consumer<Set<String>>> listeners = new CopyOnWriteArrayList<>();

    /** The issues the markers of a file show; an empty value stands for a file without issues. */
    private final Map<String, Optional<FileIssues>> written = new ConcurrentHashMap<>();

    /** Guards the mutable fields below. */
    private final Object lock = new Object();

    private final Set<String> pending = new LinkedHashSet<>();

    /** The files whose text is not the one their issues belong to, that cannot be read or do not exist. */
    private final Set<String> waiting = new HashSet<>();

    /** The files to try again. */
    private final Set<String> failed = new HashSet<>();

    /** How often each file failed in a row. */
    private final Map<String, Integer> failures = new HashMap<>();

    /** Whether markers of files the issues do not mention have to be looked for. */
    private boolean searchLeftovers;

    /** {@code null} until the first issues arrive. */
    private volatile ProjectIssuesSnapshot snapshot;

    private volatile boolean disposed;

    /**
     * Creates a projector that follows the preference "show issues in the Problems view".
     *
     * @param project the project, not {@code null}
     */
    public MarkerProjector(IProject project)
    {
        this(project, () -> Platform.getPreferencesService().getBoolean(SonarqPlugin.PLUGIN_ID,
            PreferenceConstants.PREF_SHOW_MARKERS, true, null), DELAY, UnsavedFiles.getInstance());
    }

    /**
     * @param project the project, not {@code null}
     * @param enabled whether markers are wanted at all, not {@code null}
     * @param delay how long to collect changes, in milliseconds
     * @param unsaved the files with unsaved changes, not {@code null}
     */
    MarkerProjector(IProject project, BooleanSupplier enabled, long delay, UnsavedFiles unsaved)
    {
        this.project = Objects.requireNonNull(project);
        this.enabled = enabled;
        this.delay = delay;
        this.unsaved = unsaved;
        job = Job.create(Messages.MarkerSyncJob_Name, (IJobFunction)this::run);
        job.setSystem(true);
        retryJob = Job.create(Messages.MarkerSyncJob_Name, monitor ->
        {
            retryFailed();
        });
        retryJob.setSystem(true);
        unsaved.addListener(savedListener);
        project.getWorkspace().addResourceChangeListener(resourceListener, IResourceChangeEvent.POST_CHANGE);
        InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID).addPreferenceChangeListener(preferenceListener);
    }

    @Override
    public void issuesChanged(ProjectIssuesSnapshot newSnapshot, Set<String> changedPaths)
    {
        synchronized (lock)
        {
            if (snapshot == null)
            {
                pending.addAll(newSnapshot.files().keySet());
                searchLeftovers = true;
            }
            snapshot = newSnapshot;
            pending.addAll(changedPaths);
        }
        schedule();
    }

    /** Checks the markers of all files again. */
    public void refresh()
    {
        synchronized (lock)
        {
            if (snapshot == null)
            {
                return;
            }
            pending.addAll(snapshot.files().keySet());
            searchLeftovers = true;
        }
        schedule();
    }

    /**
     * Tells whether the markers of a file show the given issues.
     *
     * @param path the project-relative path, not {@code null}
     * @param issues the issues, or {@code null} for a file without any
     * @return {@code true} when nothing is left to write
     */
    public boolean isWritten(String path, FileIssues issues)
    {
        Optional<FileIssues> shown = written.get(path);
        return shown != null && shown.equals(Optional.ofNullable(issues)) && enabled.getAsBoolean();
    }

    /**
     * Adds a listener for finished files. It is called in the job, after the resource change event of the operation,
     * also for files whose markers were right already.
     *
     * @param listener gets the project-relative paths, not {@code null}
     */
    public void addListener(Consumer<Set<String>> listener)
    {
        listeners.add(listener);
    }

    /**
     * @param listener the listener to remove, not {@code null}
     */
    public void removeListener(Consumer<Set<String>> listener)
    {
        listeners.remove(listener);
    }

    /** Stops following the project. The present markers stay. */
    public void dispose()
    {
        disposed = true;
        job.cancel();
        retryJob.cancel();
        unsaved.removeListener(savedListener);
        listeners.clear();
        project.getWorkspace().removeResourceChangeListener(resourceListener);
        InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID).removePreferenceChangeListener(preferenceListener);
    }

    /**
     * @return the job that writes the markers, for tests to wait for
     */
    Job job()
    {
        return job;
    }

    private void schedule()
    {
        if (!disposed)
        {
            // Scheduling a waiting job changes nothing, a running one runs once more.
            job.schedule(delay);
        }
    }

    /** Notices that a file whose issues wait for its text was saved or created. */
    private void resourcesChanged(IResourceChangeEvent event)
    {
        IResourceDelta delta = event.getDelta() != null ? event.getDelta().findMember(project.getFullPath()) : null;
        if (delta == null)
        {
            return;
        }
        boolean found = false;
        synchronized (lock)
        {
            for (String path : List.copyOf(waiting))
            {
                IResourceDelta file = delta.findMember(IPath.fromPortableString(path));
                if (file != null && (file.getKind() == IResourceDelta.ADDED
                    || file.getKind() == IResourceDelta.CHANGED && (file.getFlags() & IResourceDelta.CONTENT) != 0))
                {
                    waiting.remove(path);
                    pending.add(path);
                    found = true;
                }
            }
        }
        if (found)
        {
            schedule();
        }
    }

    /** Continues with a file whose unsaved changes are gone. */
    private void saved(IFile file)
    {
        if (!project.equals(file.getProject()))
        {
            return;
        }
        String path = file.getProjectRelativePath().toString();
        synchronized (lock)
        {
            if (!waiting.remove(path))
            {
                return;
            }
            pending.add(path);
        }
        schedule();
    }

    private void retryFailed()
    {
        synchronized (lock)
        {
            waiting.removeAll(failed);
            pending.addAll(failed);
            failed.clear();
        }
        schedule();
    }

    private IStatus run(IProgressMonitor monitor)
    {
        Set<String> paths = takePending();
        if (!project.isAccessible())
        {
            return Status.OK_STATUS;
        }
        List<Plan> batch = new ArrayList<>();
        int size = 0;
        while (!paths.isEmpty() && !monitor.isCanceled() && !disposed)
        {
            String path = paths.iterator().next();
            paths.remove(path);
            Plan plan = plan(path);
            if (plan == null)
            {
                continue;
            }
            batch.add(plan);
            size += plan.size();
            if (size >= BATCH_SIZE)
            {
                write(batch);
                batch.clear();
                size = 0;
            }
        }
        if (monitor.isCanceled() || disposed)
        {
            batch.forEach(plan -> paths.add(plan.path()));
        }
        else
        {
            write(batch);
        }
        if (!paths.isEmpty())
        {
            synchronized (lock)
            {
                pending.addAll(paths);
            }
        }
        return Status.OK_STATUS;
    }

    private Set<String> takePending()
    {
        boolean search;
        Set<String> paths;
        synchronized (lock)
        {
            search = searchLeftovers;
            searchLeftovers = false;
            paths = new LinkedHashSet<>(pending);
            pending.clear();
        }
        if (search && project.isAccessible())
        {
            try
            {
                for (IMarker marker : project.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_INFINITE))
                {
                    paths.add(marker.getResource().getProjectRelativePath().toString());
                }
            }
            catch (CoreException e)
            {
                log(e);
            }
        }
        return paths;
    }

    /**
     * Computes the markers of a file without locking anything.
     *
     * @return the plan, or {@code null} when nothing can be written now
     */
    private Plan plan(String path)
    {
        IFile file = project.getFile(IPath.fromPortableString(path));
        FileIssues issues = snapshot.files().get(path);
        try
        {
            if (!WorkspaceFiles.existsAfterRefresh(file))
            {
                waitForText(path, file, issues, IResource.NULL_STAMP);
                return null;
            }
            if (issues == null || !enabled.getAsBoolean())
            {
                return new Plan(path, file, issues, file.getModificationStamp(), List.of(), null);
            }
            if (unsaved.contains(file))
            {
                waitForSave(path, file);
                return removalOfGone(path, file, issues);
            }
            boolean textNeeded = needsText(issues);
            FileText text = textNeeded ? FileText.read(file) : null;
            if (textNeeded && text == null)
            {
                tryLater(path);
                return null;
            }
            if (text != null && issues.text() != null && !SourceText.of(text.text()).sameLines(issues.text()))
            {
                waitForText(path, file, issues, text.stamp());
                return null;
            }
            TextOffsets offsets = text != null ? TextOffsets.of(text.text()) : null;
            List<Map<String, Object>> wanted = new ArrayList<>();
            for (MergedIssue merged : issues.issues())
            {
                Map<String, Object> attributes = IssueMarkers.attributesOf(merged, offsets);
                if (attributes != null)
                {
                    wanted.add(attributes);
                }
            }
            return new Plan(path, file, issues, text != null ? text.stamp() : file.getModificationStamp(), wanted,
                null);
        }
        catch (CoreException e)
        {
            log(e);
            tryLater(path);
            return null;
        }
    }

    /**
     * Plans to remove the markers of issues that do not exist any more, leaving all others as they are.
     *
     * @return the plan, or {@code null} when there is no such marker
     */
    private static Plan removalOfGone(String path, IFile file, FileIssues issues) throws CoreException
    {
        Set<Object> present = new HashSet<>();
        issues.issues().forEach(merged -> present.add(merged.id().value()));
        List<Long> gone = new ArrayList<>();
        MarkerChanges.present(file).forEach((id, attributes) ->
        {
            if (!present.contains(attributes.get(IssueMarkers.ATTR_ISSUE_KEY)))
            {
                gone.add(id);
            }
        });
        return gone.isEmpty() ? null
            : new Plan(path, file, issues, file.getModificationStamp(), List.of(), List.copyOf(gone));
    }

    private static boolean needsText(FileIssues issues)
    {
        return issues.text() != null
            || issues.issues().stream().anyMatch(merged -> IssueMarkers.hasLine(merged.place()));
    }

    /** Puts a file off until its editors have no unsaved changes. */
    private void waitForSave(String path, IFile file)
    {
        written.remove(path);
        synchronized (lock)
        {
            waiting.add(path);
        }
        if (!unsaved.contains(file))
        {
            // The file was saved before anyone waited for it.
            retry(path);
        }
    }

    /** Leaves the markers of a file that cannot be read or written as they are and tries again a little later. */
    private void tryLater(String path)
    {
        written.remove(path);
        synchronized (lock)
        {
            waiting.add(path);
            if (failures.merge(path, 1, Integer::sum) > MAX_RETRIES)
            {
                return;
            }
            failed.add(path);
        }
        if (!disposed)
        {
            retryJob.schedule(delay * RETRY_FACTOR);
        }
    }

    /**
     * Puts a file off until its text changes.
     *
     * @param stamp the modification stamp of the text that does not fit
     */
    private void waitForText(String path, IFile file, FileIssues issues, long stamp)
    {
        written.remove(path);
        if (issues == null)
        {
            return;
        }
        synchronized (lock)
        {
            waiting.add(path);
        }
        if (file.getModificationStamp() != stamp)
        {
            // The file was saved before anyone waited for it.
            retry(path);
        }
    }

    private void retry(String path)
    {
        synchronized (lock)
        {
            waiting.remove(path);
            pending.add(path);
        }
        schedule();
    }

    private void write(List<Plan> batch)
    {
        if (disposed)
        {
            return;
        }
        Set<String> done = new HashSet<>();
        List<Plan> different = new ArrayList<>();
        for (Plan plan : batch)
        {
            try
            {
                if (plan.changes().isEmpty())
                {
                    finish(plan, done);
                }
                else
                {
                    different.add(plan);
                }
            }
            catch (CoreException e)
            {
                // A marker went away meanwhile; the operation compares again.
                different.add(plan);
            }
        }
        if (!different.isEmpty())
        {
            ISchedulingRule rule = MultiRule.combine(different.stream().map(Plan::file)
                .toArray(ISchedulingRule[]::new));
            try
            {
                project.getWorkspace().run(monitor -> different.forEach(plan -> writeFile(plan, done)), rule,
                    IWorkspace.AVOID_UPDATE, null);
            }
            catch (CoreException e)
            {
                log(e);
                different.stream().map(Plan::path).filter(path -> !done.contains(path)).forEach(this::tryLater);
            }
        }
        if (!done.isEmpty())
        {
            listeners.forEach(listener -> listener.accept(Set.copyOf(done)));
        }
    }

    /**
     * Writes the markers of one file; must run in a workspace operation. A failure does not stop the others.
     *
     * <p>The operation may have waited long for its files, so everything the plan depends on is checked again.
     */
    private void writeFile(Plan plan, Set<String> done)
    {
        if (disposed)
        {
            return;
        }
        try
        {
            if (!isCurrent(plan))
            {
                retry(plan.path());
                return;
            }
            plan.changes().apply(plan.file());
            if (plan.gone() == null)
            {
                finish(plan, done);
            }
        }
        catch (CoreException e)
        {
            log(e);
            tryLater(plan.path());
        }
    }

    private boolean isCurrent(Plan plan)
    {
        IFile file = plan.file();
        return Objects.equals(snapshot.files().get(plan.path()), plan.issues()) && file.exists()
            && file.getModificationStamp() == plan.stamp() && (plan.wanted().isEmpty() || !unsaved.contains(file));
    }

    private void finish(Plan plan, Set<String> done)
    {
        written.put(plan.path(), Optional.ofNullable(plan.issues()));
        done.add(plan.path());
        synchronized (lock)
        {
            waiting.remove(plan.path());
            failures.remove(plan.path());
        }
    }

    private static void log(CoreException e)
    {
        Platform.getLog(MarkerProjector.class).warn(e.getMessage(), e);
    }

    /**
     * The markers one file has to have.
     *
     * @param path the project-relative path
     * @param file the file
     * @param issues the issues the markers show, {@code null} when there are none
     * @param stamp the modification stamp of the text the offsets belong to
     * @param wanted the attributes of the markers
     * @param gone the ids of the markers to remove when nothing else may be changed, otherwise {@code null}
     */
    private record Plan(String path, IFile file, FileIssues issues, long stamp, List<Map<String, Object>> wanted,
        List<Long> gone)
    {
        int size()
        {
            return Math.max(1, gone != null ? gone.size() : wanted.size());
        }

        MarkerChanges changes() throws CoreException
        {
            return gone != null ? new MarkerChanges(List.of(), Map.of(), gone)
                : MarkerChanges.between(MarkerChanges.present(file), wanted);
        }
    }
}
