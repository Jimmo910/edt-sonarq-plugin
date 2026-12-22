/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import static org.junit.Assert.assertFalse;

import java.util.LinkedHashMap;
import java.util.Map;

import org.eclipse.core.resources.IFile;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.AnnotationModel;
import org.eclipse.jface.text.source.IAnnotationModel;

/** An open module without a workbench. Its "markers" are annotations of a type of their own. */
final class FakeEditor implements EditorDocument
{
    static final String MARKER = "marker";

    final Document document;

    final AnnotationModel model;

    /** The markers of the file by text. */
    final Map<String, Position> markers = new LinkedHashMap<>();

    boolean dirty;

    /** A disposed editor must not be used any more. */
    boolean disposed;

    private final IFile file;

    FakeEditor(IFile file, String text)
    {
        this(file, new Document(text), new AnnotationModel());
        model.connect(document);
    }

    private FakeEditor(IFile file, Document document, AnnotationModel model)
    {
        this.file = file;
        this.document = document;
        this.model = model;
    }

    /** Another editor of the same file. */
    FakeEditor second()
    {
        return new FakeEditor(file, document, model);
    }

    /** Adds a marker the way the annotation model of the workbench notices one. */
    void addMarker(String text, int offset, int length)
    {
        markers.put(text, new Position(offset, length));
        model.addAnnotation(new Annotation(MARKER, true, text), new Position(offset, length));
    }

    @Override
    public IFile file()
    {
        return file;
    }

    @Override
    public IDocument document()
    {
        return document;
    }

    @Override
    public IAnnotationModel model()
    {
        return model;
    }

    @Override
    public boolean isDirty()
    {
        return dirty;
    }

    @Override
    public boolean isMarker(Annotation annotation)
    {
        assertFalse("used after it was closed", disposed);
        return MARKER.equals(annotation.getType());
    }

    @Override
    public Map<Annotation, Position> createMarkerAnnotations()
    {
        assertFalse("used after it was closed", disposed);
        Map<Annotation, Position> annotations = new LinkedHashMap<>();
        markers.forEach((text, position) -> annotations.put(new Annotation(MARKER, true, text),
            new Position(position.getOffset(), position.getLength())));
        return annotations;
    }
}
