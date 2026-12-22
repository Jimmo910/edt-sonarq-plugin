/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import org.eclipse.core.resources.IFile;
import org.eclipse.jface.text.source.Annotation;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;

/** An issue shown directly in an open editor, without a marker. It looks the same as the marker's annotation. */
public final class SonarAnnotation extends Annotation
{
    /** The annotation type of blocker and critical issues, declared in {@code plugin.xml}. */
    public static final String TYPE_IMPORTANT = SonarqPlugin.PLUGIN_ID + ".importantIssue"; //$NON-NLS-1$

    /** The annotation type of all other issues, declared in {@code plugin.xml}. */
    public static final String TYPE_OTHER = SonarqPlugin.PLUGIN_ID + ".otherIssue"; //$NON-NLS-1$

    private final IFile file;

    private volatile MergedIssue issue;

    /**
     * @param file the file of the editor, may be {@code null} in tests
     * @param issue the issue, not {@code null}
     */
    SonarAnnotation(IFile file, MergedIssue issue)
    {
        super(typeOf(issue.issue().severity()), false, IssueMarkers.displayMessage(issue.issue()));
        this.file = file;
        this.issue = issue;
    }

    /**
     * @param severity the severity, not {@code null}
     * @return the annotation type, never {@code null}. Markers get the same one through their marker severity
     */
    public static String typeOf(SonarSeverity severity)
    {
        return switch (severity)
        {
            case BLOCKER, CRITICAL -> TYPE_IMPORTANT;
            case MAJOR, MINOR, INFO -> TYPE_OTHER;
        };
    }

    /**
     * @return the file of the issue
     */
    public IFile file()
    {
        return file;
    }

    /**
     * @return the issue as of the last snapshot, never {@code null}. Its line may be older than the position of
     *     this annotation, which follows the edits
     */
    public MergedIssue issue()
    {
        return issue;
    }

    /**
     * Tells whether another state of the issue looks the same, so that this annotation can stay.
     *
     * @param other the other state, not {@code null}
     * @return {@code true} for the same issue with the same type and text
     */
    boolean canShow(MergedIssue other)
    {
        return issue.id().equals(other.id()) && getType().equals(typeOf(other.issue().severity()))
            && getText().equals(IssueMarkers.displayMessage(other.issue()));
    }

    /**
     * @param newIssue a state this annotation {@link #canShow can show}, not {@code null}
     */
    void update(MergedIssue newIssue)
    {
        issue = newIssue;
    }
}
