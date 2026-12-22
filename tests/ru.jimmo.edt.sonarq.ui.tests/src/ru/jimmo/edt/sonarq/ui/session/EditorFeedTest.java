/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.AnnotationModel;
import org.eclipse.jface.text.source.IAnnotationModel;
import org.junit.Test;

import ru.jimmo.edt.sonarq.ui.editors.EditorDocument;

/** Tests for {@link EditorFeed}. */
public class EditorFeedTest
{
    private final IFile file =
        ResourcesPlugin.getWorkspace().getRoot().getProject("editor-feed-test").getFile("a.bsl");

    private final ManualScheduler scheduler = new ManualScheduler();

    private final List<String> log = new ArrayList<>();

    private final EditorFeed feed = new EditorFeed(new EditorFeed.Target()
    {
        @Override
        public void changed(IFile changed, String text, boolean unsaved)
        {
            log.add((unsaved ? "*" : "") + text);
        }

        @Override
        public void closed(IFile closed)
        {
            log.add("closed");
        }

        @Override
        public void activated(IFile activated)
        {
            log.add("activated");
        }
    }, scheduler, scheduler);

    private final Document document = new Document("a\nb\nc");

    private final Editor editor = new Editor(file, document);

    @Test
    public void aBurstOfTypingIsPassedOnce() throws Exception
    {
        feed.opened(editor);
        assertEquals(List.of("a\nb\nc"), log);
        log.clear();
        type("1");
        for (int i = 0; i < 20; i++)
        {
            scheduler.advance(100);
            type("x");
        }
        assertEquals(List.of(), log);
        scheduler.advance(EditorFeed.TYPING_PAUSE - 1);
        assertEquals(List.of(), log);
        scheduler.advance(1);
        assertEquals(List.of("*" + document.get()), log);
        scheduler.advance(10 * EditorFeed.TYPING_PAUSE);
        assertEquals(1, log.size());
    }

    private void type(String text) throws BadLocationException
    {
        editor.dirty = true;
        document.replace(document.getLength(), 0, text);
    }

    @Test
    public void savingDoesNotWait() throws Exception
    {
        feed.opened(editor);
        type("1");
        log.clear();
        editor.dirty = false;
        feed.dirtyChanged(editor);
        assertEquals(List.of("a\nb\nc1"), log);
        scheduler.advance(EditorFeed.TYPING_PAUSE);
        assertEquals("the pause is over", 1, log.size());
    }

    @Test
    public void aQuickSaveIsPassedAsAnEdit() throws Exception
    {
        feed.opened(editor);
        type("1");
        feed.dirtyChanged(editor);
        log.clear();
        editor.dirty = false;
        feed.dirtyChanged(editor);
        assertEquals(List.of("*a\nb\nc1", "a\nb\nc1"), log);
    }

    @Test
    public void suppressionsAndDeletedLinesDoNotWait() throws Exception
    {
        feed.opened(editor);
        scheduler.advance(EditorFeed.QUICK_PERIOD);
        log.clear();
        editor.dirty = true;
        document.replace(0, 1, "// BSLLS:X-off\na\n// BSLLS:X-on");
        scheduler.advance(EditorFeed.QUICK_PAUSE);
        assertEquals(1, log.size());

        document.replace(0, document.getLineOffset(1), "");
        type("x");
        scheduler.advance(EditorFeed.QUICK_PAUSE);
        assertEquals("not more than twice a second", 1, log.size());
        scheduler.advance(EditorFeed.QUICK_PERIOD - EditorFeed.QUICK_PAUSE);
        assertEquals(2, log.size());
        assertEquals("*" + document.get(), log.get(1));
    }

    @Test
    public void theLastEditorClosesTheModule() throws Exception
    {
        Editor second = new Editor(file, document);
        feed.opened(editor);
        feed.opened(second);
        feed.activated(second);
        log.clear();
        feed.closed(editor);
        assertEquals(List.of(), log);
        feed.closed(second);
        assertEquals(List.of("closed"), log);
        type("1");
        scheduler.advance(EditorFeed.TYPING_PAUSE);
        assertEquals(1, log.size());
    }

    @Test
    public void nothingIsPassedAfterTheEnd() throws Exception
    {
        feed.opened(editor);
        type("1");
        log.clear();
        feed.stop();
        type("2");
        feed.activated(editor);
        scheduler.advance(EditorFeed.TYPING_PAUSE);
        assertEquals(List.of(), log);
        assertEquals(0, scheduler.timers());
    }

    private static final class Editor implements EditorDocument
    {
        private final IFile file;

        private final Document document;

        private final AnnotationModel model = new AnnotationModel();

        private boolean dirty;

        Editor(IFile file, Document document)
        {
            this.file = file;
            this.document = document;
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
            return false;
        }

        @Override
        public Map<Annotation, Position> createMarkerAnnotations()
        {
            return Map.of();
        }
    }
}
