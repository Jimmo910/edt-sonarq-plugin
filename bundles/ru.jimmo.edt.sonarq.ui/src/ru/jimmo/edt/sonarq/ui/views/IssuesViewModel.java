/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import org.eclipse.core.resources.IProject;
import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.ui.Messages;

/**
 * What the SonarQube Issues view shows: the selected project, the issues loaded for it, and the state of the
 * refresh and of the server analysis, which run independently of each other.
 *
 * <p>SWT-free, so the rules behind the status line can be tested without a display. Touched only on the UI
 * thread.
 */
final class IssuesViewModel
{
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss"); //$NON-NLS-1$

    private static final DateTimeFormatter DATE_TIME_FORMAT =
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"); //$NON-NLS-1$

    private static final String PART_SEPARATOR = " | "; //$NON-NLS-1$

    /** How the last refresh ended; a running or a cancelled one does not make the loaded issues any newer. */
    private enum ListState
    {
        NOT_CONFIGURED,
        LOADED,
        FAILED,
        CANCELLED
    }

    private IProject project;
    private LoadedIssues loaded;
    private ListState listState = ListState.NOT_CONFIGURED;
    private boolean refreshing;
    private String refreshPhase;
    private String refreshError;
    private int missingFiles;
    private IProject analysisProject;
    private boolean analysisRunning;
    private String analysisText;

    /**
     * The selected project.
     *
     * @return the project, or {@code null} when none has been selected yet
     */
    IProject project()
    {
        return project;
    }

    /**
     * The issues on screen. They always belong to {@link #project()}.
     *
     * @return the issues, or {@code null} when none are loaded
     */
    LoadedIssues loaded()
    {
        return loaded;
    }

    /**
     * Selects a project, dropping the issues of the previous one.
     *
     * @param newProject the project, not {@code null}
     * @return {@code true} when the project changed and the tree has to be rebuilt
     */
    boolean select(IProject newProject)
    {
        if (newProject.equals(project))
        {
            return false;
        }
        project = newProject;
        loaded = null;
        missingFiles = 0;
        refreshError = null;
        refreshPhase = null;
        refreshing = false;
        listState = ListState.NOT_CONFIGURED;
        return true;
    }

    /** Records that the selected project cannot be loaded because its settings are incomplete. */
    void notConfigured()
    {
        refreshError = null;
        refreshing = false;
        listState = ListState.NOT_CONFIGURED;
    }

    /** Records the start of a refresh; the outcome of a finished analysis has been seen by now. */
    void refreshStarted()
    {
        refreshPhase = null;
        refreshing = true;
        if (!analysisRunning)
        {
            analysisText = null;
        }
    }

    /**
     * Records the phase a running local analysis has reached.
     *
     * @param phase the phase name, not {@code null}
     */
    void refreshPhase(String phase)
    {
        refreshPhase = phase;
    }

    /**
     * Tells whether a refresh has started and not ended yet.
     *
     * @return {@code true} while refreshing
     */
    boolean refreshing()
    {
        return refreshing;
    }

    /**
     * Applies the result of a refresh.
     *
     * @param issues the issues, loaded for {@link #project()}, not {@code null}
     */
    void refreshLoaded(LoadedIssues issues)
    {
        loaded = issues;
        missingFiles = 0;
        refreshError = null;
        refreshing = false;
        listState = ListState.LOADED;
    }

    /**
     * Records a failed refresh; the previously loaded issues stay and are reported as outdated.
     *
     * @param message the full error message, not {@code null}
     */
    void refreshFailed(String message)
    {
        refreshError = message;
        refreshing = false;
        listState = ListState.FAILED;
    }

    /** Records a cancelled refresh: back to the loaded issues, if there are any, outdated or not. */
    void refreshCancelled()
    {
        refreshing = false;
        if (loaded == null)
        {
            listState = ListState.CANCELLED;
        }
    }

    /**
     * Replaces the snapshot after a suppression edited a file. The result of a refresh that is still running
     * predates the edit and will be dropped, so that refresh no longer counts as running.
     *
     * @param snapshot the renumbered snapshot, not {@code null}
     */
    void snapshotEdited(IssueSnapshot snapshot)
    {
        loaded = loaded.withSnapshot(snapshot);
        refreshing = false;
    }

    /**
     * Records how many issues of the snapshot got no marker because their file does not exist.
     *
     * @param count the number of issues
     */
    void missingFiles(int count)
    {
        missingFiles = count;
    }

    /**
     * Records the start of a server analysis.
     *
     * @param analyzedProject the project being analyzed, not {@code null}
     */
    void analysisStarted(IProject analyzedProject)
    {
        analysisProject = analyzedProject;
        analysisRunning = true;
        analysisText = null;
    }

    /**
     * Records the progress or the outcome of the server analysis.
     *
     * @param text the text to show, or {@code null} for none
     */
    void analysisReported(String text)
    {
        analysisText = text;
    }

    /** Records that the server analysis ended; its last text stays until the next refresh. */
    void analysisFinished()
    {
        analysisRunning = false;
    }

    /**
     * The status line. A server analysis, when there is something to say about it, comes before the list.
     *
     * @return the text, never {@code null}
     */
    String text()
    {
        String list = listText();
        if (analysisText == null)
        {
            return list;
        }
        String analysis = analysisProject.equals(project) ? analysisText
            : analysisProject.getName() + ": " + analysisText; //$NON-NLS-1$
        return analysis + PART_SEPARATOR + list;
    }

    /**
     * The tooltip of the status line, for texts that may not fit into it.
     *
     * @return the tooltip, or {@code null} when none is needed
     */
    String tooltip()
    {
        if (errorDetails() == null)
        {
            return analysisText != null ? text() : null;
        }
        return analysisText != null ? text() + System.lineSeparator() + refreshError : refreshError;
    }

    /**
     * The full message of the refresh error on screen.
     *
     * @return the message, or {@code null} when a refresh is running or the last one did not fail
     */
    String errorDetails()
    {
        return !refreshing && listState == ListState.FAILED ? refreshError : null;
    }

    private String listText()
    {
        if (refreshing)
        {
            return refreshPhase == null ? Messages.IssuesView_Status_Running
                : Messages.LocalProgress_Task + ": " + refreshPhase; //$NON-NLS-1$
        }
        return switch (listState)
        {
            case NOT_CONFIGURED -> outdated(Messages.IssuesView_Status_NotConfigured);
            case LOADED -> loadedText();
            case FAILED -> outdated(
                NLS.bind(Messages.IssuesView_Status_Error, SonarIssuesView.headlineOf(refreshError)));
            case CANCELLED -> Messages.IssuesView_Status_Cancelled;
        };
    }

    private String outdated(String reason)
    {
        return loaded == null ? reason
            : NLS.bind(Messages.IssuesView_Status_Outdated,
                loadedAt(loaded.snapshot().loadedAt(), LocalDate.now(), ZoneId.systemDefault()), reason);
    }

    /**
     * Formats the moment a list was loaded, with the date when that was not today.
     *
     * @param moment the moment, not {@code null}
     * @param today the current date, not {@code null}
     * @param zone the time zone to show, not {@code null}
     * @return the text, never {@code null}
     */
    static String loadedAt(Instant moment, LocalDate today, ZoneId zone)
    {
        boolean sameDay = moment.atZone(zone).toLocalDate().equals(today);
        return (sameDay ? TIME_FORMAT : DATE_TIME_FORMAT).withZone(zone).format(moment);
    }

    private String loadedText()
    {
        IssueSnapshot snapshot = loaded.snapshot();
        Integer count = Integer.valueOf(snapshot.issues().size());
        String time = TIME_FORMAT.withZone(ZoneId.systemDefault()).format(snapshot.loadedAt());
        String branch = loaded.branchState().branchesSupported() ? loaded.branchState().effectiveBranch() : null;
        String text = branch != null
            ? NLS.bind(Messages.IssuesView_Status_Loaded, new Object[] { count, branch, time })
            : NLS.bind(Messages.IssuesView_Status_LoadedNoBranch, count, time);
        if (snapshot.truncated())
        {
            text += "  " + NLS.bind(SonarIssuesView.truncationMessage(loaded.local()), //$NON-NLS-1$
                count, Integer.valueOf(snapshot.serverTotal()));
        }
        // Both counts describe issues in the tree that have no Problems-view marker: the first never resolved
        // to a project path, the second resolved to a file that does not exist (issue #6).
        long notShownInProblems = IssueTreeBuilder.countUnmapped(loaded.entries()) + missingFiles;
        if (notShownInProblems > 0)
        {
            text += NLS.bind(Messages.IssuesView_Status_UnmappedCount, Long.valueOf(notShownInProblems));
        }
        return text;
    }
}
