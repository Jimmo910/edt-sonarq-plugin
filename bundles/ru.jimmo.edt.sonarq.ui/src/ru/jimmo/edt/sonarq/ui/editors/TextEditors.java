/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import org.eclipse.core.runtime.Adapters;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.text.ITextOperationTarget;
import org.eclipse.jface.text.source.ISourceViewer;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.texteditor.ITextEditor;
import org.osgi.framework.Bundle;

/** Finds text editors inside workbench parts. Must be used in the UI thread. */
public final class TextEditors
{
    private static final String XTEXT_BUNDLE = "org.eclipse.xtext.ui"; //$NON-NLS-1$

    private static final String XTEXT_EDITOR = "org.eclipse.xtext.ui.editor.XtextEditor"; //$NON-NLS-1$

    private TextEditors()
    {
    }

    /**
     * Finds the text editor a part shows.
     *
     * <p>EDT opens most modules in a page of a multi-page editor. Such a page does not give its editor away as an
     * {@link ITextEditor}, but only as an {@code XtextEditor}. That class is looked up by name, because this
     * plug-in does not depend on Xtext.
     *
     * @param part the part, may be {@code null}
     * @return the part itself, or the text editor in its active page; {@code null} when there is none
     */
    public static ITextEditor of(IWorkbenchPart part)
    {
        ITextEditor editor = Adapters.adapt(part, ITextEditor.class);
        if (editor != null || part == null)
        {
            return editor;
        }
        Class<?> xtextEditor = xtextEditorClass();
        return xtextEditor != null && part.getAdapter(xtextEditor) instanceof ITextEditor embedded ? embedded : null;
    }

    /**
     * @param editor the editor, not {@code null}
     * @return its viewer, or {@code null} when it is not created yet or not known
     */
    public static ISourceViewer viewerOf(ITextEditor editor)
    {
        return editor.getAdapter(ITextOperationTarget.class) instanceof ISourceViewer viewer ? viewer : null;
    }

    private static Class<?> xtextEditorClass()
    {
        Bundle bundle = Platform.getBundle(XTEXT_BUNDLE);
        if (bundle == null || bundle.getState() != Bundle.ACTIVE)
        {
            // No editor of this kind can be open. Loading the class would start the bundle.
            return null;
        }
        try
        {
            return bundle.loadClass(XTEXT_EDITOR);
        }
        catch (ClassNotFoundException e)
        {
            return null;
        }
    }
}
