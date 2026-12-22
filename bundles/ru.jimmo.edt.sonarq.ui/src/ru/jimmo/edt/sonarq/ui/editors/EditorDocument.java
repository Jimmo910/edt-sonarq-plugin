/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.Map;

import org.eclipse.core.resources.IFile;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IAnnotationModel;

/**
 * A module open in one text editor. Two editors of one file share the document and the annotation model.
 *
 * <p>Must be used in the UI thread, except for {@link #file()} and {@link #isMarker}.
 */
public interface EditorDocument
{
    /**
     * @return the file, never {@code null}
     */
    IFile file();

    /**
     * @return the text being edited, never {@code null}
     */
    IDocument document();

    /**
     * @return the annotation model of the document, never {@code null}
     */
    IAnnotationModel model();

    /**
     * @return whether the document has unsaved changes
     */
    boolean isDirty();

    /**
     * @param annotation an annotation of the model, not {@code null}
     * @return whether it stands for a marker of a SonarQube issue
     */
    boolean isMarker(Annotation annotation);

    /**
     * Creates annotations for all markers of SonarQube issues the file has now.
     *
     * @return new annotations with their positions, without those outside the document, never {@code null}
     */
    Map<Annotation, Position> createMarkerAnnotations();
}
