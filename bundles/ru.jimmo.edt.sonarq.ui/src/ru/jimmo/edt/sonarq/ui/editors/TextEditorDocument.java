/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.HashMap;
import java.util.Map;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IAnnotationModel;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IFileEditorInput;
import org.eclipse.ui.texteditor.IDocumentProvider;
import org.eclipse.ui.texteditor.ITextEditor;
import org.eclipse.ui.texteditor.MarkerAnnotation;

import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;

/**
 * The module of a text editor of the workbench.
 *
 * @param editor the editor
 * @param file the file
 * @param document the document
 * @param model the annotation model of the document
 */
record TextEditorDocument(ITextEditor editor, IFile file, IDocument document, IAnnotationModel model)
    implements EditorDocument
{
    private static final String MODULE_EXTENSION = "bsl"; //$NON-NLS-1$

    /**
     * @param editor the editor, not {@code null}
     * @return its module, or {@code null} when it does not show a module of the workspace
     */
    static TextEditorDocument of(ITextEditor editor)
    {
        IEditorInput input = editor.getEditorInput();
        IDocumentProvider provider = editor.getDocumentProvider();
        if (!(input instanceof IFileEditorInput fileInput) || provider == null
            || !MODULE_EXTENSION.equalsIgnoreCase(fileInput.getFile().getFileExtension()))
        {
            return null;
        }
        IDocument document = provider.getDocument(input);
        IAnnotationModel model = provider.getAnnotationModel(input);
        return document != null && model != null
            ? new TextEditorDocument(editor, fileInput.getFile(), document, model) : null;
    }

    @Override
    public boolean isDirty()
    {
        return editor.isDirty();
    }

    @Override
    public boolean isMarker(Annotation annotation)
    {
        return markerOf(annotation) != null;
    }

    @Override
    public Map<Annotation, Position> createMarkerAnnotations()
    {
        Map<Annotation, Position> annotations = new HashMap<>();
        try
        {
            for (IMarker marker : file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO))
            {
                int start = marker.getAttribute(IMarker.CHAR_START, -1);
                int end = marker.getAttribute(IMarker.CHAR_END, -1);
                if (start >= 0 && end >= start && end <= document.getLength())
                {
                    annotations.put(new MarkerAnnotation(marker), new Position(start, end - start));
                }
            }
        }
        catch (CoreException e)
        {
            Platform.getLog(getClass()).warn(e.getMessage(), e);
        }
        return annotations;
    }

    /**
     * @param annotation the annotation, not {@code null}
     * @return the marker of a SonarQube issue it stands for, or {@code null}
     */
    static IMarker markerOf(Annotation annotation)
    {
        if (!(annotation instanceof MarkerAnnotation markerAnnotation))
        {
            return null;
        }
        // The type of the annotation is known even when the marker is already deleted.
        String type = annotation.getType();
        return SonarAnnotation.TYPE_IMPORTANT.equals(type) || SonarAnnotation.TYPE_OTHER.equals(type)
            ? markerAnnotation.getMarker() : null;
    }
}
