/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import static org.junit.Assert.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.ui.IEditorReference;
import org.eclipse.ui.IPartService;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.texteditor.ITextEditor;
import org.junit.After;
import org.junit.Test;

/** Tests for {@link WorkbenchEditors} with a fake workbench whose window has two restored editors. */
public class WorkbenchEditorsTest
{
    private final Map<ITextEditor, EditorDocument> shown = new HashMap<>();

    private final List<String> log = new ArrayList<>();

    private final ITextEditor first = editor("a.bsl");

    private final ITextEditor second = editor("b.bsl");

    private final IWorkbenchPage page = fake(IWorkbenchPage.class, Map.of("getEditorReferences",
        new IEditorReference[] { reference(first), reference(second) }, "getActiveEditor", second));

    private final IWorkbenchWindow window = fake(IWorkbenchWindow.class,
        Map.of("getPartService", fake(IPartService.class, Map.of()), "getPages", new IWorkbenchPage[] { page },
            "getActivePage", page));

    private final OpenEditors editors = new OpenEditors(shown::get);

    private final WorkbenchEditors watch = new WorkbenchEditors(fake(IWorkbench.class,
        Map.of("getWorkbenchWindows", new IWorkbenchWindow[] { window }, "getActiveWorkbenchWindow", window)),
        editors);

    @After
    public void tearDown()
    {
        watch.uninstall();
    }

    private ITextEditor editor(String name)
    {
        ITextEditor editor = fake(ITextEditor.class, Map.of());
        shown.put(editor, new FakeEditor(file(name), ""));
        return editor;
    }

    private static IFile file(String name)
    {
        return ResourcesPlugin.getWorkspace().getRoot().getProject("workbench-editors-test").getFile(name);
    }

    private static IEditorReference reference(ITextEditor editor)
    {
        return fake(IEditorReference.class, Map.of("getPart", editor, "getEditor", editor));
    }

    /** Makes an object that gives fixed answers, {@code null} from all other methods. */
    private static <T> T fake(Class<T> type, Map<String, Object> answers)
    {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type },
            (proxy, method, arguments) -> switch (method.getName())
            {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == arguments[0];
                case "toString" -> type.getSimpleName();
                default -> answers.get(method.getName());
            }));
    }

    private void listen()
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
    public void theActiveOneOfTheRestoredEditorsIsTold()
    {
        listen();
        watch.install();
        assertEquals(List.of("+a.bsl", "+b.bsl", "!b.bsl"), log);
    }

    @Test
    public void anotherInputOfTheActiveEditorIsAnActivation()
    {
        watch.install();
        listen();
        log.clear();
        shown.put(second, new FakeEditor(file("c.bsl"), ""));
        watch.partInputChanged(reference(second));
        assertEquals(List.of("-b.bsl", "+c.bsl", "!c.bsl"), log.stream().distinct().toList());

        log.clear();
        shown.put(first, new FakeEditor(file("d.bsl"), ""));
        watch.partInputChanged(reference(first));
        assertEquals("the user does not work in this one", List.of("-a.bsl", "+d.bsl"), log);
    }
}
