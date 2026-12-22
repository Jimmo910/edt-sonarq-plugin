/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.IWorkspaceRunnable;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.suppress.LineAnchor;
import ru.jimmo.edt.sonarq.ui.resources.WorkspaceFiles;
import ru.jimmo.edt.sonarq.ui.views.IssueEntry;

/**
 * Synchronizes the transient {@value IssueMarkers#MARKER_TYPE} markers on workspace files with a list
 * of SonarQube issue entries.
 */
public final class IssueMarkerSynchronizer
{
    private final WaitingIssues waiting;

    /** Creates a synchronizer that respects the unsaved changes in the editors of the workbench. */
    public IssueMarkerSynchronizer()
    {
        this(WaitingIssues.INSTANCE);
    }

    /**
     * @param waiting takes the issues of files with unsaved changes, not {@code null}
     */
    IssueMarkerSynchronizer(WaitingIssues waiting)
    {
        this.waiting = waiting;
    }

    /**
     * Replaces all issue markers on the given project with markers derived from the given entries.
     *
     * <p>May be called from any thread: the marker deletion and marker creation for the whole project are
     * wrapped in a single {@link IWorkspaceRunnable}, so callers do not need to switch to a UI or worker
     * thread themselves.</p>
     *
     * <p>A file that already exists on disk (e.g. written by a local analysis run) but was not yet picked up
     * by the workspace is still recognized instead of being wrongly reported as missing (issue #6) - but only
     * the entries that actually need it are refreshed, one path at a time (see
     * {@link WorkspaceFiles#existsAfterRefresh}, which the editor navigation and the quick-suppress action
     * share, so they keep working when this synchronization is switched off entirely).
     * A full-depth {@link IProject#refreshLocal} of the project used to run first, unconditionally: on the
     * large 1C configurations this plugin targets that is seconds of I/O while holding the project scheduling
     * rule, blocking builds, edits and saves - on every manual refresh, after every suppression and on every
     * auto-sync cycle, including the whole of server mode, where nothing was ever written behind the
     * workspace's back.</p>
     *
     * @param project the EDT project whose markers are replaced, not {@code null}
     * @param entries the issue entries to materialize as markers, not {@code null}; an entry whose
     *     {@link IssueEntry#relativePath()} is {@code null} is skipped and counted in neither field of the
     *     returned {@link MarkerSyncResult} - its component never mapped to a project path at all (see
     *     {@link ru.jimmo.edt.sonarq.ui.views.IssueTreeBuilder#countUnmapped})
     * @return the created-versus-missing-file marker counts, never {@code null}
     * @throws CoreException when the workspace operation fails
     */
    public MarkerSyncResult sync(IProject project, List<IssueEntry> entries) throws CoreException
    {
        return sync(project, entries, () -> true);
    }

    /**
     * Replaces all issue markers on the given project with markers derived from the given entries, unless
     * {@code stillCurrent} reports that the entries have been superseded.
     *
     * <p>The fence is evaluated <em>inside</em> the workspace operation, i.e. while this thread already holds
     * the project's scheduling rule and immediately before the first marker is deleted, so between the check
     * and the write no other marker writer can slip in: any newer state must have been published before the
     * check to be seen at all, and any state published after it cannot start writing until this operation has
     * released the rule (see {@link MarkerStateVersion} for what the fence protects against). A superseded run
     * deletes and creates nothing.
     *
     * <p>The markers of a file with unsaved changes stay as they are and follow the edits. Its entries are written
     * once it is saved, and are in neither count of the result.
     *
     * @param project the EDT project whose markers are replaced, not {@code null}
     * @param entries the issue entries to materialize as markers, not {@code null}
     * @param stillCurrent tells whether the entries are still the project's current issue state; evaluated
     *     once, under the project's rule, before anything is deleted, not {@code null}
     * @return the created-versus-missing-file marker counts, or {@link MarkerSyncResult#superseded()} when
     *     {@code stillCurrent} said no, never {@code null}
     * @throws CoreException when the workspace operation fails
     */
    public MarkerSyncResult sync(IProject project, List<IssueEntry> entries, BooleanSupplier stillCurrent)
        throws CoreException
    {
        int[] created = new int[1];
        int[] missingFile = new int[1];
        boolean[] abandoned = new boolean[1];
        IWorkspaceRunnable runnable = monitor ->
        {
            if (!stillCurrent.getAsBoolean())
            {
                abandoned[0] = true;
                return;
            }
            Map<IFile, WaitingIssues.Waiting> unsaved = new HashMap<>();
            waiting.unsaved().of(project).forEach(file -> unsaved.put(file,
                new WaitingIssues.Waiting(new ArrayList<>(), file.getModificationStamp())));
            deleteMarkers(project, unsaved.keySet());
            RecentTexts texts = new RecentTexts();
            for (IssueEntry entry : entries)
            {
                WaitingIssues.Waiting later = entry.relativePath() != null && !unsaved.isEmpty()
                    ? unsaved.get(project.getFile(entry.relativePath())) : null;
                if (later != null)
                {
                    later.entries().add(entry);
                    continue;
                }
                switch (createMarker(project, entry, texts))
                {
                    case CREATED -> created[0]++;
                    case MISSING_FILE -> missingFile[0]++;
                    case SKIPPED_UNMAPPED ->
                    {
                        // No project path at all; not this method's concern, see countUnmapped.
                    }
                }
            }
            waiting.replace(project, unsaved);
        };
        project.getWorkspace().run(runnable, project, IWorkspace.AVOID_UPDATE, null);
        return abandoned[0] ? MarkerSyncResult.superseded() : new MarkerSyncResult(created[0], missingFile[0]);
    }

    /**
     * Writes the markers of a file that had unsaved changes during the last synchronization. Does nothing when it
     * has some again.
     *
     * <p>If the text was changed, an issue is only put on a line that carries its anchor. Otherwise its present
     * marker, which followed the edits, stays, and an issue without one is shown without a line.
     *
     * @param file the file, not {@code null}
     * @throws CoreException when the workspace operation fails
     */
    void syncWaiting(IFile file) throws CoreException
    {
        file.getWorkspace().run(monitor ->
        {
            WaitingIssues.Waiting issues = waiting.get(file);
            if (issues == null || waiting.unsaved().contains(file))
            {
                return;
            }
            FileText text = file.exists() ? FileText.read(file) : null;
            if (text == null)
            {
                // The present markers stay until the next synchronization.
                return;
            }
            waiting.remove(file);
            boolean sameText = text.stamp() == issues.stamp();
            IDocument document = new Document(text.text());
            TextOffsets offsets = TextOffsets.of(text.text());
            Map<Long, Map<String, Object>> present = MarkerChanges.present(file);
            List<Map<String, Object>> wanted = new ArrayList<>();
            for (IssueEntry entry : issues.entries())
            {
                SonarIssue issue = entry.issue();
                wanted.add(sameText || issue.line() <= 0
                    ? IssueMarkers.attributesOf(issue, null, rangeOf(issue, () -> offsets))
                    : attributesIn(document, offsets, issue, present.values()));
            }
            MarkerChanges.between(present, wanted).apply(file);
        }, file.getProject(), IWorkspace.AVOID_UPDATE, null);
    }

    /** Finds the place of an issue in a text that was changed since the analysis. */
    private static Map<String, Object> attributesIn(IDocument document, TextOffsets offsets, SonarIssue issue,
        Collection<Map<String, Object>> present)
    {
        int line = LineAnchor.resolveLine(document, issue.line(), issue.lineAnchor());
        if (LineAnchor.isResolved(line))
        {
            SonarIssue moved = issue.withLine(line);
            return IssueMarkers.attributesOf(moved, null, rangeOf(moved, () -> offsets));
        }
        return present.stream()
            .filter(attributes -> issue.key().equals(attributes.get(IssueMarkers.ATTR_ISSUE_KEY))).findFirst()
            .orElseGet(() -> IssueMarkers.attributesOf(issue.movedTo(0, null, LineAnchor.NONE), null, null));
    }

    private static void deleteMarkers(IProject project, Set<IFile> except) throws CoreException
    {
        if (except.isEmpty())
        {
            project.deleteMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_INFINITE);
            return;
        }
        IMarker[] markers = project.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_INFINITE);
        project.getWorkspace().deleteMarkers(Arrays.stream(markers)
            .filter(marker -> !except.contains(marker.getResource())).toArray(IMarker[]::new));
    }

    /**
     * Removes all issue markers from every resource in the workspace.
     *
     * <p>The deletion is wrapped in an {@link IWorkspaceRunnable} scheduled on the workspace root rule, so
     * it serializes with any in-flight {@link #sync(IProject, List)} call (whose project rule is contained
     * within the root rule) instead of racing it.</p>
     *
     * @throws CoreException when the marker deletion fails
     */
    public void clearAll() throws CoreException
    {
        ResourcesPlugin.getWorkspace().run(monitor ->
        {
            waiting.clear();
            ResourcesPlugin.getWorkspace().getRoot()
                .deleteMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_INFINITE);
        }, ResourcesPlugin.getWorkspace().getRoot(), IWorkspace.AVOID_UPDATE, null);
    }

    private static MarkerOutcome createMarker(IProject project, IssueEntry entry, RecentTexts texts)
        throws CoreException
    {
        String relativePath = entry.relativePath();
        if (relativePath == null)
        {
            return MarkerOutcome.SKIPPED_UNMAPPED;
        }
        IFile file = project.getFile(relativePath);
        if (!WorkspaceFiles.existsAfterRefresh(file))
        {
            return MarkerOutcome.MISSING_FILE;
        }
        SonarIssue issue = entry.issue();
        IMarker marker = file.createMarker(IssueMarkers.MARKER_TYPE);
        marker.setAttributes(IssueMarkers.attributesOf(issue, null, rangeOf(issue, () -> texts.of(file))));
        return MarkerOutcome.CREATED;
    }

    /**
     * Finds the characters to underline.
     *
     * @return the characters, or {@code null} when the saved text does not have the line the issue is anchored to
     */
    private static TextOffsets.CharRange rangeOf(SonarIssue issue, Supplier<TextOffsets> text)
    {
        if (issue.line() <= 0 || issue.lineAnchor().isEmpty())
        {
            return null;
        }
        TextOffsets offsets = text.get();
        if (issue.line() > offsets.lines()
            || !LineAnchor.matches(issue.lineAnchor(), offsets.line(issue.line())))
        {
            return null;
        }
        return offsets.locate(issue.line(), issue.range()).orElse(null);
    }

    /** The texts read last. The entries of one file mostly follow each other. */
    private static final class RecentTexts
    {
        private static final int LIMIT = 16;

        private final Map<IFile, TextOffsets> texts = new LinkedHashMap<>(LIMIT, 0.75f, true);

        TextOffsets of(IFile file)
        {
            TextOffsets known = texts.get(file);
            if (known != null)
            {
                return known;
            }
            FileText read = FileText.read(file);
            TextOffsets offsets = TextOffsets.of(read != null ? read.text() : ""); //$NON-NLS-1$
            texts.put(file, offsets);
            if (texts.size() > LIMIT)
            {
                texts.remove(texts.keySet().iterator().next());
            }
            return offsets;
        }
    }

    /** The outcome of a single {@link #createMarker} call. */
    private enum MarkerOutcome
    {
        /** A marker was created for the entry. */
        CREATED,
        /** The entry resolved to a project path, but no file exists there even after the refresh. */
        MISSING_FILE,
        /** The entry's component never mapped to a project path; {@link #sync} does not count this. */
        SKIPPED_UNMAPPED
    }
}
