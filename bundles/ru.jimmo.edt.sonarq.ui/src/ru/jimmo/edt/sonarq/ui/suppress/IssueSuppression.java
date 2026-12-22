/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.suppress;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.text.BadLocationException;

import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.suppress.BslSuppression;
import ru.jimmo.edt.sonarq.core.suppress.SuppressionOutcome;
import ru.jimmo.edt.sonarq.core.suppress.SuppressionResult;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.editors.EditorDocument;
import ru.jimmo.edt.sonarq.ui.editors.OpenEditors;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;
import ru.jimmo.edt.sonarq.ui.resources.AnchorMemory;

/**
 * Suppresses an issue in the source text and tells the user when that is not possible. Must be used in the UI
 * thread.
 */
public final class IssueSuppression
{
    private IssueSuppression()
    {
    }

    /**
     * Suppresses the issue of a marker.
     *
     * @param marker the marker of an issue, not {@code null}
     */
    public static void suppress(IMarker marker)
    {
        new SuppressMarkerResolution(BslSuppression
            .bareRuleKey(marker.getAttribute(IssueMarkers.ATTR_RULE_KEY, ""))).run(marker); //$NON-NLS-1$
    }

    /**
     * Suppresses an issue of the store. Only an issue with a verified line can be suppressed; the line a server
     * reported is never used unchecked.
     *
     * @param file the file of the issue, not {@code null}
     * @param issue the issue, not {@code null}
     * @param line the 1-based line the issue is at now: that of the issue itself, or the line of its annotation
     *     when the text was edited since. The line anchor of the issue has the last word
     * @return what was done, never {@code null}
     */
    public static SuppressionResult suppress(IFile file, MergedIssue issue, int line)
    {
        SuppressionResult result;
        try
        {
            result = apply(file, issue, line);
        }
        catch (CoreException | BadLocationException e)
        {
            Platform.getLog(IssueSuppression.class).error(e.getMessage(), e);
            result = SuppressionResult.refused(SuppressionOutcome.NO_BUFFER);
        }
        if (!result.inserted())
        {
            SuppressMarkerResolution.openDialog(Messages.Suppress_Refused_Title,
                SuppressionMessages.describe(result.outcome()));
        }
        return result;
    }

    /**
     * Writes the comments into the open editor, or into the file when it is not open.
     *
     * <p>Unlike the line of a marker, the place of a merged issue belongs to the edited text, so unsaved changes
     * are no obstacle: the anchor is compared with that very text.
     */
    static SuppressionResult apply(IFile file, MergedIssue issue, int line)
        throws CoreException, BadLocationException
    {
        if (issue.place() != IssuePlace.LINE)
        {
            return SuppressionResult.refused(SuppressionOutcome.ANCHOR_MISSING);
        }
        String ruleKey = issue.issue().ruleKey();
        String anchor = issue.issue().lineAnchor();
        EditorDocument open = OpenEditors.getInstance().find(file);
        boolean unsaved = open != null && open.isDirty();
        SuppressionResult result = open != null ? BslSuppression.insert(open.document(), line, ruleKey, anchor)
            : SuppressionApplier.apply(file, line, ruleKey, anchor, null);
        if (result.inserted() && !unsaved)
        {
            AnchorMemory.suppressionApplied(file.getProject(), file.getProjectRelativePath().toString(),
                issue.id().value(), result.line());
            updateMarkers(file, issue.id().value(), result.line());
        }
        return result;
    }

    /** Removes the marker of the suppressed issue and moves the others, until the next snapshot is written. */
    private static void updateMarkers(IFile file, String issueKey, int codeLine) throws CoreException
    {
        for (IMarker marker : file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO))
        {
            if (issueKey.equals(marker.getAttribute(IssueMarkers.ATTR_ISSUE_KEY, ""))) //$NON-NLS-1$
            {
                SuppressMarkerResolution.renumberFileMarkers(file, marker, codeLine);
                return;
            }
        }
    }
}
