/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IPropertyListener;
import org.eclipse.ui.texteditor.ITextEditor;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.ui.markers.UnsavedFiles;

/** Tests for {@link OpenEditors} with fake text editors. */
public class OpenEditorsTest
{
    private final IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject("open-editors-test");

    private final IFile first = project.getFile("a.bsl");

    private final IFile second = project.getFile("b.bsl");

    private final Map<ITextEditor, EditorDocument> shown = new HashMap<>();

    private final List<IPropertyListener> propertyListeners = new ArrayList<>();

    private final List<String> log = new ArrayList<>();

    private final OpenEditors editors = new OpenEditors(shown::get);

    private final Object part = new Object();

    private final ITextEditor editor = textEditor();

    @Before
    public void setUp()
    {
        editors.addListener(new OpenEditors.Listener()
        {
            @Override
            public void opened(EditorDocument document)
            {
                log.add("+" + document.file().getName());
            }

            @Override
            public void closed(EditorDocument document)
            {
                log.add("-" + document.file().getName());
            }

            @Override
            public void dirtyChanged(EditorDocument document)
            {
                log.add("*" + document.file().getName());
            }

            @Override
            public void activated(EditorDocument document)
            {
                log.add("!" + document.file().getName());
            }
        });
    }

    @Test
    public void reportsAnEditorOnceUntilItCloses()
    {
        shown.put(editor, new FakeEditor(first, ""));
        editors.shown(part, editor);
        editors.shown(part, editor);
        fire(IEditorPart.PROP_DIRTY);
        editors.closed(part);
        editors.closed(part);

        assertEquals(List.of("+a.bsl", "*a.bsl", "-a.bsl"), log);
        assertTrue("no listener may stay behind", propertyListeners.isEmpty());
        assertNull(editors.find(first));
    }

    @Test
    public void aReusedEditorClosesTheOldModule()
    {
        shown.put(editor, new FakeEditor(first, ""));
        editors.shown(part, editor);
        EditorDocument next = new FakeEditor(second, "");
        shown.put(editor, next);
        fire(IEditorPart.PROP_INPUT);

        assertEquals(List.of("+a.bsl", "-a.bsl", "+b.bsl"), log);
        assertSame(next, editors.find(second));
        assertNull(editors.find(first));
    }

    @Test
    public void allPagesOfAPartCloseWithIt()
    {
        ITextEditor page = textEditor();
        shown.put(editor, new FakeEditor(first, ""));
        shown.put(page, new FakeEditor(second, ""));
        editors.shown(part, editor);
        editors.shown(part, page);
        log.clear();

        editors.closed(part);

        assertEquals(2, log.size());
        assertTrue(log.containsAll(List.of("-a.bsl", "-b.bsl")));
    }

    @Test
    public void editorsOfOtherFilesAreWatchedButNotReported()
    {
        editors.shown(part, editor);
        assertTrue(log.isEmpty());

        shown.put(editor, new FakeEditor(first, ""));
        fire(IEditorPart.PROP_INPUT);

        assertEquals(List.of("+a.bsl"), log);
    }

    @Test
    public void aFileIsUnsavedWhileOneOfItsEditorsIs()
    {
        UnsavedFiles unsaved = UnsavedFiles.getInstance();
        editors.addListener(new UnsavedFilesTracker(editors, unsaved));
        FakeEditor one = new FakeEditor(first, "");
        FakeEditor two = one.second();
        ITextEditor page = textEditor();
        shown.put(editor, one);
        shown.put(page, two);
        editors.shown(part, editor);
        editors.shown(new Object(), page);
        assertFalse(unsaved.contains(first));

        one.dirty = true;
        two.dirty = true;
        fire(IEditorPart.PROP_DIRTY);
        assertTrue(unsaved.contains(first));

        editors.closed(part);
        assertTrue("the other editor still has the changes", unsaved.contains(first));

        two.dirty = false;
        fire(IEditorPart.PROP_DIRTY);
        assertFalse(unsaved.contains(first));
    }

    @Test
    public void theActiveModuleIsToldAlsoToALaterListener()
    {
        editors.activated(part, editor);
        assertTrue("it was never shown", log.isEmpty());
        shown.put(editor, new FakeEditor(first, ""));
        editors.shown(part, editor);
        editors.activated(part, editor);
        assertEquals(List.of("+a.bsl", "!a.bsl"), log);

        assertEquals(List.of("opened", "activated"), eventsOfANewListener());
        editors.closed(part);
        assertEquals(List.of(), eventsOfANewListener());
    }

    @Test
    public void anotherInputOfTheActiveEditorIsAnActivation()
    {
        ITextEditor other = textEditor();
        shown.put(editor, new FakeEditor(first, ""));
        editors.shown(part, editor);
        editors.shown(new Object(), other);
        editors.activated(part, editor);
        shown.put(editor, new FakeEditor(second, ""));
        fire(IEditorPart.PROP_INPUT);
        assertEquals(List.of("+a.bsl", "!a.bsl", "-a.bsl", "+b.bsl", "!b.bsl"), log);

        // From a file that is not a module back to one.
        shown.remove(editor);
        fire(IEditorPart.PROP_INPUT);
        log.clear();
        shown.put(editor, new FakeEditor(first, ""));
        fire(IEditorPart.PROP_INPUT);
        assertEquals(List.of("+a.bsl", "!a.bsl"), log);
    }

    private List<String> eventsOfANewListener()
    {
        List<String> events = new ArrayList<>();
        editors.addListener(new OpenEditors.Listener()
        {
            @Override
            public void opened(EditorDocument document)
            {
                events.add("opened");
            }

            @Override
            public void closed(EditorDocument document)
            {
                // Not of interest here.
            }

            @Override
            public void dirtyChanged(EditorDocument document)
            {
                // Not of interest here.
            }

            @Override
            public void activated(EditorDocument document)
            {
                events.add("activated");
            }
        });
        return List.copyOf(events);
    }

    private void fire(int property)
    {
        List.copyOf(propertyListeners).forEach(listener -> listener.propertyChanged(editor, property));
    }

    private ITextEditor textEditor()
    {
        return (ITextEditor)Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { ITextEditor.class },
            (proxy, method, arguments) -> switch (method.getName())
            {
                case "addPropertyListener" -> propertyListeners.add((IPropertyListener)arguments[0]) ? null : null;
                case "removePropertyListener" -> propertyListeners.remove(arguments[0]) ? null : null;
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == arguments[0];
                default -> null;
            });
    }
}
