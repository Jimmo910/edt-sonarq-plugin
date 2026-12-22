/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.suppress;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.IWorkspaceRunnable;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IMarkerResolution2;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;

import ru.jimmo.edt.sonarq.core.suppress.SuppressionLineShift;
import ru.jimmo.edt.sonarq.core.suppress.SuppressionResult;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;

/**
 * The single "Suppress" quick fix {@link SuppressMarkerResolutionGenerator} offers for one issue marker
 * (issue #7).
 */
final class SuppressMarkerResolution implements IMarkerResolution2
{
    private final String bareRuleKey;

    private final MarkerRenumbering renumbering;

    private final UserNotice notice;

    /**
     * @param bareRuleKey the marker's rule key with any {@code bsl:} prefix already stripped, not
     *     {@code null}
     */
    SuppressMarkerResolution(String bareRuleKey)
    {
        this(bareRuleKey, SuppressMarkerResolution::renumberFileMarkers, SuppressMarkerResolution::openDialog);
    }

    /**
     * The seams of the two steps that follow a successful edit, so both can be driven headless: the marker
     * bookkeeping (whose failure is the case worth testing) and the channel its failure is reported through
     * (which otherwise needs a running workbench).
     *
     * @param bareRuleKey the marker's rule key with any {@code bsl:} prefix already stripped, not
     *     {@code null}
     * @param renumbering the marker bookkeeping to run after a successful edit, not {@code null}
     * @param notice the channel to tell the user through, not {@code null}
     */
    SuppressMarkerResolution(String bareRuleKey, MarkerRenumbering renumbering, UserNotice notice)
    {
        this.bareRuleKey = bareRuleKey;
        this.renumbering = renumbering;
        this.notice = notice;
    }

    @Override
    public String getLabel()
    {
        return NLS.bind(Messages.Suppress_ResolutionLabel, bareRuleKey);
    }

    @Override
    public String getDescription()
    {
        return getLabel();
    }

    @Override
    public Image getImage()
    {
        return null;
    }

    @Override
    public void run(IMarker marker)
    {
        IResource resource = marker.getResource();
        int line = marker.getAttribute(IMarker.LINE_NUMBER, -1);
        if (!(resource instanceof IFile file) || line <= 0)
        {
            return;
        }
        try
        {
            String lineAnchor = marker.getAttribute(IssueMarkers.ATTR_LINE_ANCHOR, ""); //$NON-NLS-1$
            IWorkbenchPage page = activePage();
            SuppressionResult result = SuppressionApplier.apply(file, line, bareRuleKey, lineAnchor, page);
            if (!result.inserted())
            {
                // Nothing was written, so the marker stays as it is, and the user is told why.
                notice.show(Messages.Suppress_Refused_Title, SuppressionMessages.describe(result.outcome()));
                return;
            }
            // Everything below renumbers around result.line(), not around the marker's own line number: the
            // anchor may have found the flagged code a few lines away from where this marker said it was, and
            // that is where the file really grew by two lines.
            updateMarkers(file, marker, result.line());
        }
        catch (CoreException | BadLocationException e)
        {
            Platform.getLog(getClass()).error(e.getMessage(), e);
        }
    }

    /**
     * Brings the markers of the file in step with the edit that was just written, and tells the user when that fails:
     * the comments are in the file by now, but the line numbers on the screen are wrong until the next update.
     *
     * @param file the edited file, not {@code null}
     * @param resolved the marker whose quick fix was just applied, not {@code null}
     * @param codeLine the 1-based line the comments were really wrapped around, which the anchor may have moved away
     *     from the marker's own line number
     */
    private void updateMarkers(IFile file, IMarker resolved, int codeLine)
    {
        try
        {
            renumbering.renumber(file, resolved, codeLine);
        }
        catch (CoreException | RuntimeException e)
        {
            Platform.getLog(getClass()).error(e.getMessage(), e);
            notice.show(Messages.Suppress_Stale_Title, Messages.Suppress_Stale_Message);
        }
    }

    /**
     * Deletes the resolved marker and renumbers the file's remaining issue markers for the two comment lines
     * just inserted, see {@link SuppressionLineShift}.
     *
     * <p>The next snapshot of the session writes the markers again, but it takes a moment, and until then another quick
     * fix in the same file must not trust a line that is two lines short.
     *
     * <p>Both steps run in a single {@link IWorkspaceRunnable} on the file's rule, so nobody else writes markers into a
     * half-renumbered file.
     *
     * @param file the edited file, not {@code null}
     * @param resolved the marker whose quick fix was just applied, not {@code null}; deleted by this call
     * @param codeLine the 1-based line the {@code -off}/{@code -on} comments were wrapped around
     * @throws CoreException when the workspace operation fails
     */
    static void renumberFileMarkers(IFile file, IMarker resolved, int codeLine) throws CoreException
    {
        long resolvedId = resolved.getId();
        IDocument document = SuppressionApplier.currentDocument(file, activePage());
        SuppressionOffsets offsets = document != null ? SuppressionOffsets.of(document, codeLine,
            resolved.getAttribute(IssueMarkers.ATTR_RULE_KEY, "")) : null; //$NON-NLS-1$
        IWorkspaceRunnable runnable = monitor ->
        {
            for (IMarker sibling : file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO))
            {
                if (sibling.getId() == resolvedId)
                {
                    continue;
                }
                int line = sibling.getAttribute(IMarker.LINE_NUMBER, -1);
                if (line <= 0)
                {
                    // A file-level marker carries no line to shift.
                    continue;
                }
                int shifted = SuppressionLineShift.shiftedLine(line, codeLine);
                if (shifted != line)
                {
                    moveMarker(sibling, shifted, offsets);
                }
            }
            // Last, so the loop above can still recognize it by id; a no-op if it is already gone.
            resolved.delete();
        };
        file.getWorkspace().run(runnable, file, IWorkspace.AVOID_UPDATE, null);
    }

    /**
     * Moves a marker to another line together with its underlined characters. Without known offsets the marker
     * keeps only the line, because wrong characters would be worse than none.
     */
    private static void moveMarker(IMarker marker, int line, SuppressionOffsets offsets) throws CoreException
    {
        int start = marker.getAttribute(IMarker.CHAR_START, -1);
        int end = marker.getAttribute(IMarker.CHAR_END, -1);
        boolean known = offsets != null && start >= 0 && end >= start;
        marker.setAttributes(new String[] { IMarker.LINE_NUMBER, IMarker.CHAR_START, IMarker.CHAR_END },
            new Object[] { line, known ? offsets.shift(start) : null, known ? offsets.shiftEnd(start, end) : null });
    }

    /**
     * Tells the user something about a quick fix that is not visible in the Problems view itself: that
     * nothing was written and why, or that the edit landed but the line numbers on screen did not follow.
     *
     * <p>A dialog is right here, because this only ever answers a click of the user. Skipped without a workbench.
     *
     * @param title the dialog title, not {@code null}
     * @param message the message to show, not {@code null}
     */
    static void openDialog(String title, String message)
    {
        if (!PlatformUI.isWorkbenchRunning() || PlatformUI.getWorkbench().getActiveWorkbenchWindow() == null)
        {
            // The failure is already in the log; there is nobody to show it to.
            return;
        }
        Shell shell = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell();
        MessageDialog.openInformation(shell, title, message);
    }

    private static IWorkbenchPage activePage()
    {
        if (!PlatformUI.isWorkbenchRunning() || PlatformUI.getWorkbench().getActiveWorkbenchWindow() == null)
        {
            return null;
        }
        return PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
    }

    /** The marker bookkeeping that follows a successful edit; {@link #renumberFileMarkers} in production. */
    @FunctionalInterface
    interface MarkerRenumbering
    {
        /**
         * Deletes the resolved marker and renumbers the file's remaining issue markers.
         *
         * @param file the edited file, not {@code null}
         * @param resolved the marker whose quick fix was applied, not {@code null}
         * @param codeLine the 1-based line the comments were wrapped around
         * @throws CoreException when the workspace operation fails
         */
        void renumber(IFile file, IMarker resolved, int codeLine) throws CoreException;
    }

    /** The channel this quick fix reports through; {@link #openDialog} in production. */
    @FunctionalInterface
    interface UserNotice
    {
        /**
         * Shows one message to the user.
         *
         * @param title the title, not {@code null}
         * @param message the message, not {@code null}
         */
        void show(String title, String message);
    }
}
