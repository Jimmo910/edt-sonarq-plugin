/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.Region;
import org.eclipse.ui.IEditorReference;
import org.eclipse.ui.IViewReference;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.texteditor.ITextEditor;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.ui.editors.IssueActions;
import ru.jimmo.edt.sonarq.ui.editors.TextEditors;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;
import ru.jimmo.edt.sonarq.ui.markers.TextOffsets;
import ru.jimmo.edt.sonarq.ui.resources.WorkspaceFiles;

/** Opens modules at the places of issues. Must be used in the UI thread. */
final class IssueNavigation
{
    private IssueNavigation()
    {
    }

    /**
     * Opens the module of an issue and selects its code.
     *
     * @param page the page to open the editor in, not {@code null}
     * @param file the file of the issue, not {@code null}
     * @param issue the issue, not {@code null}
     * @return whether an editor was opened; {@code false} when the file does not exist or no editor could open it
     */
    static boolean open(IWorkbenchPage page, IFile file, MergedIssue issue)
    {
        try
        {
            // A file written outside of EDT may not be known to the workspace yet.
            if (!WorkspaceFiles.existsAfterRefresh(file))
            {
                return false;
            }
            // Before the editor opens, so that the line is revealed in an editor of its final size.
            restoreMaximizedViews(page);
            ITextEditor editor = TextEditors.of(IDE.openEditor(page, file, true));
            IDocument document = editor != null
                ? editor.getDocumentProvider().getDocument(editor.getEditorInput()) : null;
            if (document != null)
            {
                IRegion region = placeOf(document, IssueActions.placeInEditor(file, issue), issue);
                editor.selectAndReveal(region.getOffset(), region.getLength());
            }
            return true;
        }
        catch (CoreException e)
        {
            Platform.getLog(IssueNavigation.class).warn(e.getMessage(), e);
            return false;
        }
    }

    /**
     * Restores the layout when a maximized view hides the editor area: opening an editor does not do that by itself,
     * and the module would open where nobody sees it. A maximized editor area and detached windows stay as they are.
     *
     * @param page the page the editor is going to open in, not {@code null}
     */
    static void restoreMaximizedViews(IWorkbenchPage page)
    {
        // A view placed inside the editor area reports the state of the area, which every editor reports too.
        for (IEditorReference editor : page.getEditorReferences())
        {
            if (page.getPartState(editor) == IWorkbenchPage.STATE_MAXIMIZED)
            {
                return;
            }
        }
        for (IViewReference view : page.getViewReferences())
        {
            // A detached view is never reported as maximized.
            if (page.getPartState(view) == IWorkbenchPage.STATE_MAXIMIZED)
            {
                page.setPartState(view, IWorkbenchPage.STATE_RESTORED);
            }
        }
    }

    /**
     * Finds the code of an issue: where its annotation moved with the edits, else where the issue says it is.
     *
     * @param document the text of the module, not {@code null}
     * @param annotation the place of the annotation, or {@code null} when there is none
     * @param issue the issue, not {@code null}
     * @return the code, the beginning of the text when the line is not known, never {@code null}
     */
    static IRegion placeOf(IDocument document, Position annotation, MergedIssue issue)
    {
        if (annotation != null)
        {
            return new Region(annotation.getOffset(), annotation.getLength());
        }
        return IssueMarkers.hasLine(issue.place())
            ? TextOffsets.of(document.get()).locate(issue.issue().line(), issue.issue().range())
                .<IRegion> map(range -> new Region(range.start(), range.length())).orElse(new Region(0, 0))
            : new Region(0, 0);
    }
}
