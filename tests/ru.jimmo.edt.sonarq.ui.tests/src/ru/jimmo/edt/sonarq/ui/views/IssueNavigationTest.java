/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.ui.IEditorReference;
import org.eclipse.ui.IViewReference;
import org.eclipse.ui.IWorkbenchPage;
import org.junit.Test;

/** Tests for the layout {@link IssueNavigation} restores before it opens a module. */
public class IssueNavigationTest
{
    private final Map<Object, Integer> views = new LinkedHashMap<>();
    private final Map<Object, Integer> editors = new LinkedHashMap<>();
    private final List<String> restored = new ArrayList<>();

    @Test
    public void aMaximizedViewIsRestored()
    {
        part(views, IViewReference.class, "navigator", IWorkbenchPage.STATE_MINIMIZED); //$NON-NLS-1$
        part(views, IViewReference.class, "issues", IWorkbenchPage.STATE_MAXIMIZED); //$NON-NLS-1$
        part(editors, IEditorReference.class, "module", IWorkbenchPage.STATE_MINIMIZED); //$NON-NLS-1$

        IssueNavigation.restoreMaximizedViews(page());

        assertEquals(List.of("issues"), restored); //$NON-NLS-1$
    }

    @Test
    public void aNormalLayoutStaysAsItIs()
    {
        part(views, IViewReference.class, "issues", IWorkbenchPage.STATE_RESTORED); //$NON-NLS-1$
        part(views, IViewReference.class, "console", IWorkbenchPage.STATE_MINIMIZED); //$NON-NLS-1$
        part(editors, IEditorReference.class, "module", IWorkbenchPage.STATE_RESTORED); //$NON-NLS-1$

        IssueNavigation.restoreMaximizedViews(page());

        assertEquals(List.of(), restored);
    }

    @Test
    public void aMaximizedEditorAreaStaysMaximizedWithAViewInsideIt()
    {
        part(views, IViewReference.class, "issues", IWorkbenchPage.STATE_MAXIMIZED); //$NON-NLS-1$
        part(editors, IEditorReference.class, "module", IWorkbenchPage.STATE_MAXIMIZED); //$NON-NLS-1$

        IssueNavigation.restoreMaximizedViews(page());

        assertEquals(List.of(), restored);
    }

    private static void part(Map<Object, Integer> parts, Class<?> type, String name, int state)
    {
        parts.put(fake(type, (proxy, method, arguments) -> switch (method.getName())
        {
            case "hashCode" -> Integer.valueOf(System.identityHashCode(proxy)); //$NON-NLS-1$
            case "equals" -> Boolean.valueOf(proxy == arguments[0]); //$NON-NLS-1$
            case "toString" -> name; //$NON-NLS-1$
            default -> null;
        }), Integer.valueOf(state));
    }

    private IWorkbenchPage page()
    {
        return fake(IWorkbenchPage.class, (_, method, arguments) -> switch (method.getName())
        {
            case "getViewReferences" -> views.keySet().toArray(IViewReference[]::new); //$NON-NLS-1$
            case "getEditorReferences" -> editors.keySet().toArray(IEditorReference[]::new); //$NON-NLS-1$
            case "getPartState" -> views.getOrDefault(arguments[0], editors.get(arguments[0])); //$NON-NLS-1$
            case "setPartState" -> //$NON-NLS-1$
            {
                assertEquals(Integer.valueOf(IWorkbenchPage.STATE_RESTORED), arguments[1]);
                restored.add(arguments[0].toString());
                yield null;
            }
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private static <T> T fake(Class<T> type, InvocationHandler handler)
    {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type },
            handler));
    }
}
