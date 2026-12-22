/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Executor;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IAnnotationModelListener;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.markers.IssueSamples;

/** Tests for {@link AnnotationProjector} with fake editors and the real annotation model of JFace. */
public class AnnotationProjectorTest
{
    private static final String TEXT = "А = 1;\nБ = 2;\nВ = 3;\n";

    private static final String PATH = "a.bsl";

    private final IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject("annotation-test");

    private final IFile file = project.getFile(PATH);

    private boolean written;

    private boolean wanted = true;

    private boolean disconnected;

    private int events;

    private final FakeEditor editor = new FakeEditor(file, TEXT);

    private final IAnnotationModelListener counter = model -> events++;

    private AnnotationProjector projector = projector(Runnable::run);

    @Test
    public void showsIssuesUntilTheMarkersAreWritten()
    {
        projector.opened(editor);
        show(IssueSamples.file(PATH, null,
            IssueSamples.issue("reported", SonarSeverity.BLOCKER, IssuePlace.REPORTED, 2, null, null),
            IssueSamples.issue("unknown", SonarSeverity.BLOCKER, IssuePlace.UNKNOWN, 0, null, null),
            IssueSamples.issue("file", SonarSeverity.BLOCKER, IssuePlace.FILE, 0, null, null)));

        assertEquals(Map.of("reported", "Б = 2;"), issues(editor));
        assertEquals(SonarAnnotation.TYPE_IMPORTANT, editor.model.getAnnotationIterator().next().getType());

        editor.addMarker("m", 0, 1);
        written = true;
        events = 0;
        projector.refresh(Set.of(PATH));

        assertEquals("one update without a gap", 1, events);
        assertEquals(Map.of(), issues(editor));
        assertEquals(1, markers(editor));
    }

    @Test
    public void unsavedChangesReplaceMarkersByIssuesInOneUpdate() throws BadLocationException
    {
        editor.addMarker("m", 0, 6);
        written = true;
        projector.opened(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));
        assertEquals("the markers show everything", 1, markers(editor));

        String edited = type("Г;\n");
        written = false;
        events = 0;
        show(IssueSamples.file(PATH, edited, IssueSamples.live("a", 2, edited),
            IssueSamples.live("new", 1, edited)));

        assertEquals(1, events);
        assertEquals("nothing is shown twice", 0, markers(editor));
        assertEquals(Map.of("a", "А = 1;", "new", "Г;"), issues(editor));
    }

    @Test
    public void issuesOfAnotherTextChangeNothingAndAnnotationsFollowTheEdit() throws BadLocationException
    {
        projector.opened(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 2, TEXT)));
        type("Г;\n");
        events = 0;

        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("b", 1, TEXT)));

        assertEquals(0, events);
        assertEquals(Map.of("a", "Б = 2;"), issues(editor));
    }

    @Test
    public void unchangedAnnotationsStayTheSameObjects() throws BadLocationException
    {
        projector.opened(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 2, TEXT)));
        Annotation before = editor.model.getAnnotationIterator().next();
        String edited = type("Г;\n");
        events = 0;

        show(IssueSamples.file(PATH, edited, IssueSamples.live("a", 3, edited)));

        assertEquals("an issue that moved with its line needs no update", 0, events);
        assertSame(before, editor.model.getAnnotationIterator().next());
        assertEquals(3, ((SonarAnnotation)before).issue().issue().line());
    }

    @Test
    public void markersWrittenWhileIssuesAreShownDoNotAppear()
    {
        projector.opened(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));

        editor.addMarker("m", 0, 6);

        assertEquals(0, markers(editor));
        assertEquals(Map.of("a", "А = 1;"), issues(editor));
    }

    @Test
    public void markersWrittenForTheSavedTextStayHiddenWhileTheUserTypes() throws BadLocationException
    {
        projector.opened(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));
        type("Г;\n");
        written = true;

        editor.addMarker("m", 0, 1);

        assertEquals(0, markers(editor));
        assertEquals(Map.of("a", "А = 1;"), issues(editor));
    }

    @Test
    public void aFileIsFollowedUntilItsLastEditorCloses()
    {
        FakeEditor second = editor.second();
        projector.opened(editor);
        projector.opened(second);
        projector.closed(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));
        assertEquals(Map.of("a", "А = 1;"), issues(editor));

        projector.closed(second);
        assertEquals(Map.of(), issues(editor));
        events = 0;
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("b", 1, TEXT)));
        editor.addMarker("m", 0, 6);

        assertEquals(Map.of(), issues(editor));
        assertEquals("the marker is left alone", 1, markers(editor));
        assertEquals(1, events);
    }

    @Test
    public void aClosedEditorIsNotUsedWhileAnotherOneShowsTheFile()
    {
        FakeEditor second = editor.second();
        projector.opened(editor);
        projector.opened(second);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));

        projector.closed(editor);
        editor.disposed = true;
        second.addMarker("m", 0, 6);
        assertEquals("the marker is hidden", 0, markers(second));

        written = true;
        projector.refresh(Set.of(PATH));
        assertEquals("the markers take over", 1, markers(second));
    }

    @Test
    public void editorsOfOtherProjectsAreIgnored()
    {
        FakeEditor other = new FakeEditor(
            ResourcesPlugin.getWorkspace().getRoot().getProject("another").getFile(PATH), TEXT);
        projector.opened(other);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));

        assertEquals(Map.of(), issues(other));
    }

    @Test
    public void disposeGivesTheEditorsBackToTheMarkers()
    {
        projector.opened(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));
        editor.addMarker("m", 0, 6);

        projector.dispose();

        assertTrue(disconnected);
        assertEquals(Map.of(), issues(editor));
        assertEquals(1, markers(editor));
    }

    @Test
    public void changesDuringAComputationCauseOneMore()
    {
        Deque<Runnable> background = new ArrayDeque<>();
        projector = projector(background::add);
        projector.opened(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));
        projector.refresh(Set.of(PATH));
        projector.refresh(Set.of(PATH));
        projector.refresh(Set.of(PATH));
        assertEquals(1, background.size());

        background.poll().run();
        assertEquals("an outdated result is not applied", Map.of(), issues(editor));
        assertEquals(1, background.size());

        background.poll().run();
        assertEquals(Map.of("a", "А = 1;"), issues(editor));
        assertTrue(background.isEmpty());
    }

    @Test
    public void aResultForAnOlderTextIsComputedAgain() throws BadLocationException
    {
        Deque<Runnable> background = new ArrayDeque<>();
        projector = projector(background::add);
        projector.opened(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));
        type("Г;\n");

        background.poll().run();
        background.poll().run();

        assertEquals("the issues do not belong to the new text", Map.of(), issues(editor));
        assertTrue(background.isEmpty());
    }

    private AnnotationProjector projector(Executor background)
    {
        editor.model.removeAnnotationModelListener(counter);
        editor.model.addAnnotationModelListener(counter);
        return new AnnotationProjector(project, (path, issues) -> written, () -> wanted, background, Runnable::run,
            () -> disconnected = true);
    }

    @Test
    public void aSwitchedOffEditorShowsNeitherMarkersNorIssues()
    {
        editor.addMarker("m", 0, 6);
        written = true;
        wanted = false;
        projector.opened(editor);
        show(IssueSamples.file(PATH, TEXT, IssueSamples.live("a", 1, TEXT)));
        assertEquals(0, markers(editor));
        assertEquals(Map.of(), issues(editor));

        written = false;
        wanted = true;
        projector.refreshAll();
        assertEquals(Map.of("a", "А = 1;"), issues(editor));
    }

    private void show(FileIssues issues)
    {
        projector.issuesChanged(IssueSamples.snapshot(issues), Set.of(PATH));
    }

    private String type(String text) throws BadLocationException
    {
        editor.document.replace(0, 0, text);
        editor.dirty = true;
        projector.dirtyChanged(editor);
        return editor.document.get();
    }

    /** The underlined texts by issue key. */
    private static Map<String, String> issues(FakeEditor editor)
    {
        Map<String, String> issues = new TreeMap<>();
        editor.model.getAnnotationIterator().forEachRemaining(annotation ->
        {
            if (annotation instanceof SonarAnnotation own)
            {
                var position = editor.model.getPosition(annotation);
                issues.put(own.issue().id().value(),
                    editor.document.get().substring(position.getOffset(), position.getOffset() + position.getLength()));
            }
        });
        return issues;
    }

    private static int markers(FakeEditor editor)
    {
        int[] count = new int[1];
        editor.model.getAnnotationIterator().forEachRemaining(annotation ->
        {
            if (editor.isMarker(annotation))
            {
                count[0]++;
            }
        });
        return count[0];
    }
}
