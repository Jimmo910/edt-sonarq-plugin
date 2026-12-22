/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.util.HashMap;
import java.util.Map;

import org.eclipse.core.resources.IMarker;

import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.suppress.LineAnchor;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/**
 * Marker type id and attribute names for the transient SonarQube issue marker contributed via
 * {@code org.eclipse.core.resources.markers} in {@code plugin.xml}.
 */
public final class IssueMarkers
{
    /** The marker type id: {@value}. */
    public static final String MARKER_TYPE = SonarqPlugin.PLUGIN_ID + ".issue"; //$NON-NLS-1$

    /** The marker attribute holding the SonarQube rule key. */
    public static final String ATTR_RULE_KEY = "ruleKey"; //$NON-NLS-1$

    /** The marker attribute holding the raw SonarQube severity name. */
    public static final String ATTR_SONAR_SEVERITY = "sonarSeverity"; //$NON-NLS-1$

    /** The marker attribute holding the server-side issue key. */
    public static final String ATTR_ISSUE_KEY = "issueKey"; //$NON-NLS-1$

    /**
     * The marker attribute holding the fingerprint of the source line the issue was reported on (see
     * {@link ru.jimmo.edt.sonarq.core.suppress.LineAnchor}).
     *
     * <p>Markers outlive the issues view and are created for every configured project by the background
     * auto-sync, so the Problems-view quick fix regularly runs with no view - and therefore no issue model -
     * behind it. Carrying the anchor on the marker itself is what lets that quick fix verify the line it is
     * about to wrap instead of trusting {@link IMarker#LINE_NUMBER}, which any edit since the last analysis
     * may have invalidated.
     */
    public static final String ATTR_LINE_ANCHOR = "lineAnchor"; //$NON-NLS-1$

    /** The marker attribute holding the message of the issue without the additions of the Problems view. */
    public static final String ATTR_ISSUE_MESSAGE = "issueMessage"; //$NON-NLS-1$

    /** The marker attribute holding the name of the {@link IssueOrigin}; absent when it is not known. */
    public static final String ATTR_ORIGIN = "issueOrigin"; //$NON-NLS-1$

    private static final String SOURCE = "SonarQube"; //$NON-NLS-1$

    private IssueMarkers()
    {
    }

    /**
     * Builds the text that names the source and the severity of an issue wherever it stands among problems of other
     * sources.
     *
     * @param issue the issue, not {@code null}
     * @return the source, the severity unless it is {@code INFO}, the message and the rule key, never {@code null}
     */
    public static String displayMessage(SonarIssue issue)
    {
        String severity = severityWord(issue.severity());
        return SOURCE + (severity != null ? ", " + severity : "") //$NON-NLS-1$ //$NON-NLS-2$
            + ": " + issue.message() + " [" + issue.ruleKey() + ']'; //$NON-NLS-1$ //$NON-NLS-2$
    }

    /**
     * @return the word for a severity, or {@code null} for the one the marker severity expresses itself
     */
    private static String severityWord(SonarSeverity severity)
    {
        return switch (severity)
        {
            case BLOCKER -> Messages.IssueMarker_Blocker;
            case CRITICAL -> Messages.IssueMarker_Critical;
            case MAJOR -> Messages.IssueMarker_Major;
            case MINOR -> Messages.IssueMarker_Minor;
            case INFO -> null;
        };
    }

    /**
     * Builds the attributes of a marker.
     *
     * @param issue the issue, not {@code null}
     * @param origin who reported it, or {@code null} when it is not known
     * @param range the characters to underline, or {@code null} when only the line is known
     * @return the attributes, never {@code null}
     */
    public static Map<String, Object> attributesOf(SonarIssue issue, IssueOrigin origin,
        TextOffsets.CharRange range)
    {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(IMarker.MESSAGE, displayMessage(issue));
        attributes.put(IMarker.SEVERITY, toMarkerSeverity(issue.severity()));
        if (issue.line() > 0)
        {
            attributes.put(IMarker.LINE_NUMBER, issue.line());
            if (range != null)
            {
                attributes.put(IMarker.CHAR_START, range.start());
                attributes.put(IMarker.CHAR_END, range.end());
            }
        }
        attributes.put(ATTR_RULE_KEY, issue.ruleKey());
        attributes.put(ATTR_SONAR_SEVERITY, issue.severity().name());
        attributes.put(ATTR_ISSUE_KEY, issue.key());
        attributes.put(ATTR_ISSUE_MESSAGE, issue.message());
        attributes.put(ATTR_LINE_ANCHOR, issue.lineAnchor());
        if (origin != null)
        {
            attributes.put(ATTR_ORIGIN, origin.name());
        }
        return attributes;
    }

    /**
     * Builds the attributes of the marker of a merged issue. The line anchor, which allows to suppress the issue,
     * is only written for a verified line.
     *
     * @param merged the issue, not {@code null}
     * @param offsets the offsets of the text its place refers to, or {@code null} when it is not read
     * @return the attributes, or {@code null} when the issue gets no marker because its place is unknown
     */
    static Map<String, Object> attributesOf(MergedIssue merged, TextOffsets offsets)
    {
        SonarIssue issue = merged.issue();
        switch (merged.place())
        {
            case LINE ->
            {
                // The issue is complete as it is.
            }
            case REPORTED -> issue = issue.withAnchor(LineAnchor.NONE);
            case FILE -> issue = issue.movedTo(0, null, LineAnchor.NONE);
            case PROJECT, OUTSIDE, UNKNOWN ->
            {
                return null;
            }
        }
        Map<String, Object> attributes = attributesOf(issue, merged.origin(),
            offsets != null ? offsets.locate(issue.line(), issue.range()).orElse(null) : null);
        attributes.put(ATTR_ISSUE_KEY, merged.id().value());
        return attributes;
    }

    /**
     * @param place the place of an issue, not {@code null}
     * @return whether the issue has a line that can be underlined
     */
    public static boolean hasLine(IssuePlace place)
    {
        return place == IssuePlace.LINE || place == IssuePlace.REPORTED;
    }

    /**
     * Maps a SonarQube severity to an {@link IMarker} severity.
     *
     * <p>Never {@link IMarker#SEVERITY_ERROR}: EDT would count the issue as an error of the project and put a red
     * cross on the tab of the editor. The annotation types in {@code plugin.xml} depend on this mapping.
     *
     * @param severity the SonarQube severity, not {@code null}
     * @return {@link IMarker#SEVERITY_WARNING} for {@code BLOCKER} and {@code CRITICAL},
     *     {@link IMarker#SEVERITY_INFO} for all others
     */
    public static int toMarkerSeverity(SonarSeverity severity)
    {
        return switch (severity)
        {
            case BLOCKER, CRITICAL -> IMarker.SEVERITY_WARNING;
            case MAJOR, MINOR, INFO -> IMarker.SEVERITY_INFO;
        };
    }
}
