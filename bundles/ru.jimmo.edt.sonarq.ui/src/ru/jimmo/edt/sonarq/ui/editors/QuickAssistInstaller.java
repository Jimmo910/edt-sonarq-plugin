/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import org.eclipse.jface.text.quickassist.IQuickAssistAssistant;
import org.eclipse.jface.text.source.ISourceViewerExtension3;

/** Adds the quick fixes of SonarQube issues to those every module editor offers itself. */
final class QuickAssistInstaller implements OpenEditors.Listener
{
    @Override
    public void opened(EditorDocument editor)
    {
        IQuickAssistAssistant assistant = assistantOf(editor);
        if (assistant != null && !(assistant.getQuickAssistProcessor() instanceof SonarQuickAssistProcessor))
        {
            assistant.setQuickAssistProcessor(new SonarQuickAssistProcessor(assistant.getQuickAssistProcessor()));
        }
    }

    @Override
    public void closed(EditorDocument editor)
    {
        IQuickAssistAssistant assistant = assistantOf(editor);
        if (assistant != null && assistant.getQuickAssistProcessor() instanceof SonarQuickAssistProcessor own
            && own.original() != null)
        {
            assistant.setQuickAssistProcessor(own.original());
        }
    }

    @Override
    public void dirtyChanged(EditorDocument editor)
    {
        // The quick fixes do not depend on it.
    }

    private static IQuickAssistAssistant assistantOf(EditorDocument editor)
    {
        return editor instanceof TextEditorDocument document
            && TextEditors.viewerOf(document.editor()) instanceof ISourceViewerExtension3 viewer
                ? viewer.getQuickAssistAssistant() : null;
    }
}
