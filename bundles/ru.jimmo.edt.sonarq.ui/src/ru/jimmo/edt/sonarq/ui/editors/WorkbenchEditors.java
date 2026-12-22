/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import org.eclipse.jface.dialogs.IPageChangeProvider;
import org.eclipse.jface.dialogs.IPageChangedListener;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IEditorReference;
import org.eclipse.ui.IPartListener2;
import org.eclipse.ui.IWindowListener;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.IWorkbenchPartReference;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.texteditor.ITextEditor;

import ru.jimmo.edt.sonarq.ui.markers.UnsavedFiles;

/**
 * Watches the editors of all workbench windows and keeps {@link OpenEditors} up to date. Must be used in the UI
 * thread.
 *
 * <p>A page of a multi-page editor creates its text editor when it is shown for the first time, so the active page
 * is looked at whenever a part or a page is activated.
 *
 * <p>A failure here is logged and never reaches the workbench or the editor.
 */
public final class WorkbenchEditors implements IWindowListener, IPartListener2
{
    private static WorkbenchEditors instance;

    private final IWorkbench workbench;

    private final OpenEditors editors;

    private final QuickAssistInstaller quickAssist = new QuickAssistInstaller();

    private final UnsavedFilesTracker unsaved;

    /** One listener object for all multi-page editors; adding it twice has no effect. */
    private final IPageChangedListener pageListener = event ->
    {
        if (event.getSource() instanceof IWorkbenchPart part)
        {
            look(part);
            activate(part);
        }
    };

    /**
     * @param workbench the running workbench, not {@code null}
     * @param editors gets the editors, not {@code null}
     */
    WorkbenchEditors(IWorkbench workbench, OpenEditors editors)
    {
        this.workbench = workbench;
        this.editors = editors;
        unsaved = new UnsavedFilesTracker(editors, UnsavedFiles.getInstance());
    }

    /**
     * Starts watching, unless it is started already.
     *
     * @param workbench the running workbench, not {@code null}
     */
    public static void start(IWorkbench workbench)
    {
        if (instance == null)
        {
            instance = new WorkbenchEditors(workbench, OpenEditors.getInstance());
            guarded(instance::install);
        }
    }

    /** Stops watching and gives the editors back as they were. */
    public static void stop()
    {
        if (instance != null)
        {
            guarded(instance::uninstall);
            instance = null;
        }
    }

    private static void guarded(Runnable action)
    {
        try
        {
            action.run();
        }
        catch (RuntimeException | LinkageError e)
        {
            FailureLog.log(WorkbenchEditors.class, e);
        }
    }

    /** Begins to watch, and tells about the editors open now and the active one. */
    void install()
    {
        editors.addListener(unsaved);
        editors.addListener(quickAssist);
        workbench.addWindowListener(this);
        for (IWorkbenchWindow window : workbench.getWorkbenchWindows())
        {
            windowOpened(window);
        }
        // Nobody will tell about the restored editor the user goes on working in.
        IEditorPart active = activeEditor();
        if (active != null)
        {
            activate(active);
        }
    }

    private IEditorPart activeEditor()
    {
        IWorkbenchWindow window = workbench.getActiveWorkbenchWindow();
        IWorkbenchPage page = window != null ? window.getActivePage() : null;
        return page != null ? page.getActiveEditor() : null;
    }

    /** Ends the watching. */
    void uninstall()
    {
        workbench.removeWindowListener(this);
        for (IWorkbenchWindow window : workbench.getWorkbenchWindows())
        {
            window.getPartService().removePartListener(this);
            for (IWorkbenchPage page : window.getPages())
            {
                for (IEditorReference reference : page.getEditorReferences())
                {
                    if (reference.getEditor(false) instanceof IPageChangeProvider provider)
                    {
                        provider.removePageChangedListener(pageListener);
                    }
                }
            }
        }
        // The unsaved changes do not end with this plug-in.
        editors.removeListener(unsaved);
        editors.clear();
        editors.removeListener(quickAssist);
    }

    /** Looks for the text editor the part shows now. */
    private void look(IWorkbenchPart part)
    {
        if (part instanceof IEditorPart)
        {
            guarded(() -> lookAtEditor(part));
        }
    }

    private void lookAtEditor(IWorkbenchPart part)
    {
        if (part instanceof IPageChangeProvider provider)
        {
            provider.addPageChangedListener(pageListener);
        }
        ITextEditor editor = TextEditors.of(part);
        if (editor != null)
        {
            editors.shown(part, editor);
        }
    }

    /** Tells that the user works in the text editor the part shows now, if it shows one. */
    private void activate(IWorkbenchPart part)
    {
        if (part instanceof IEditorPart)
        {
            guarded(() ->
            {
                ITextEditor editor = TextEditors.of(part);
                if (editor != null)
                {
                    editors.activated(part, editor);
                }
            });
        }
    }

    private void look(IWorkbenchPartReference reference)
    {
        IWorkbenchPart part = reference.getPart(false);
        if (part != null)
        {
            look(part);
        }
    }

    @Override
    public void windowOpened(IWorkbenchWindow window)
    {
        window.getPartService().addPartListener(this);
        for (IWorkbenchPage page : window.getPages())
        {
            for (IEditorReference reference : page.getEditorReferences())
            {
                look(reference);
            }
        }
    }

    @Override
    public void windowClosed(IWorkbenchWindow window)
    {
        window.getPartService().removePartListener(this);
    }

    @Override
    public void windowActivated(IWorkbenchWindow window)
    {
        // Parts report themselves.
    }

    @Override
    public void windowDeactivated(IWorkbenchWindow window)
    {
        // Parts report themselves.
    }

    @Override
    public void partOpened(IWorkbenchPartReference reference)
    {
        look(reference);
    }

    @Override
    public void partVisible(IWorkbenchPartReference reference)
    {
        look(reference);
    }

    @Override
    public void partActivated(IWorkbenchPartReference reference)
    {
        look(reference);
        IWorkbenchPart part = reference.getPart(false);
        if (part != null)
        {
            activate(part);
        }
    }

    @Override
    public void partInputChanged(IWorkbenchPartReference reference)
    {
        look(reference);
        IWorkbenchPart part = reference.getPart(false);
        if (part != null && part == activeEditor())
        {
            activate(part);
        }
    }

    @Override
    public void partClosed(IWorkbenchPartReference reference)
    {
        IWorkbenchPart part = reference.getPart(false);
        if (part != null)
        {
            guarded(() -> editors.closed(part));
        }
    }
}
