/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import org.eclipse.core.resources.IFile;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.DocumentEvent;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentListener;

import ru.jimmo.edt.sonarq.ui.editors.EditorDocument;
import ru.jimmo.edt.sonarq.ui.editors.OpenEditors;

/**
 * Passes the texts of the open modules on: at once when a module is opened, saved or restored, and after a pause while
 * the user types. An edit that can only remove issues, that is a suppression comment or deleted lines, does not wait
 * for the pause, so that the issues disappear with it.
 *
 * <p>Must be used in the UI thread, where it does nothing but copy a text once per pause.
 */
final class EditorFeed implements OpenEditors.Listener
{
    /** How long the user has to stop typing, in milliseconds. */
    static final long TYPING_PAUSE = 700;

    /** How long to collect the parts of one edit that does not wait, in milliseconds. */
    static final long QUICK_PAUSE = 50;

    /** The shortest time between two edits that do not wait, for a user who holds a key; in milliseconds. */
    static final long QUICK_PERIOD = 500;

    private final Target target;

    private final SessionScheduler scheduler;

    private final Executor ui;

    private final Map<IFile, OpenModule> modules = new HashMap<>();

    private boolean stopped;

    /**
     * @param target gets the texts, not {@code null}
     * @param scheduler measures the pauses, not {@code null}
     * @param ui runs tasks in the UI thread, not {@code null}
     */
    EditorFeed(Target target, SessionScheduler scheduler, Executor ui)
    {
        this.target = target;
        this.scheduler = scheduler;
        this.ui = ui;
    }

    @Override
    public void opened(EditorDocument editor)
    {
        if (stopped)
        {
            return;
        }
        OpenModule module = modules.get(editor.file());
        if (module == null || module.document != editor.document())
        {
            if (module != null)
            {
                module.stop();
            }
            module = new OpenModule(editor.file(), editor.document());
            modules.put(editor.file(), module);
        }
        module.editors.add(editor);
        module.pass();
    }

    @Override
    public void closed(EditorDocument editor)
    {
        OpenModule module = modules.get(editor.file());
        if (module == null || !module.editors.remove(editor) || !module.editors.isEmpty())
        {
            return;
        }
        modules.remove(editor.file());
        module.stop();
        target.closed(editor.file());
    }

    @Override
    public void dirtyChanged(EditorDocument editor)
    {
        OpenModule module = modules.get(editor.file());
        if (module != null && module.isDirty())
        {
            module.edited = true;
        }
        if (module != null && (!module.isDirty() || module.timer.isIdle()))
        {
            // Saved or restored; the first edit is followed by its own change of the document.
            module.pass();
        }
    }

    @Override
    public void activated(EditorDocument editor)
    {
        if (!stopped)
        {
            target.activated(editor.file());
        }
    }

    /** Stops following the editors. */
    void stop()
    {
        stopped = true;
        List.copyOf(modules.values()).forEach(OpenModule::stop);
        modules.clear();
    }

    /** Gets the texts, in the UI thread, so it must return at once. */
    interface Target
    {
        /**
         * @param file the opened or changed module, not {@code null}
         * @param text a copy of its text, not {@code null}
         * @param unsaved whether it differs from the saved one
         */
        void changed(IFile file, String text, boolean unsaved);

        /**
         * @param file the module that is not open any more, not {@code null}
         */
        void closed(IFile file);

        /**
         * @param file the module the user works in now, not {@code null}
         */
        void activated(IFile file);
    }

    /** One open file with all its editors. */
    private final class OpenModule implements IDocumentListener
    {
        private final IFile file;

        private final IDocument document;

        private final Set<EditorDocument> editors = new HashSet<>();

        private final LaneTimer timer = new LaneTimer(scheduler, ui, this::pass);

        /** Whether the timer runs for an edit that does not wait. */
        private boolean quick;

        private long lastPassed;

        /** Whether there are unsaved changes nobody was told of. */
        private boolean edited;

        /** Whether the edit that is being made can only remove issues. */
        private boolean removing;

        OpenModule(IFile file, IDocument document)
        {
            this.file = file;
            this.document = document;
            document.addDocumentListener(this);
        }

        boolean isDirty()
        {
            return editors.stream().anyMatch(EditorDocument::isDirty);
        }

        void pass()
        {
            timer.cancel();
            quick = false;
            lastPassed = scheduler.now();
            boolean unsaved = isDirty();
            if (edited && !unsaved)
            {
                // Saved before the pause was over: without this nobody would know that the user changed it.
                target.changed(file, document.get(), true);
            }
            edited = false;
            target.changed(file, document.get(), unsaved);
        }

        void stop()
        {
            timer.cancel();
            document.removeDocumentListener(this);
        }

        @Override
        public void documentAboutToBeChanged(DocumentEvent event)
        {
            removing = SuppressedLines.mayContainComment(event.getText() != null ? event.getText() : "") //$NON-NLS-1$
                || event.getLength() > 0 && removesLines(event);
        }

        private boolean removesLines(DocumentEvent event)
        {
            try
            {
                return document.getLineOfOffset(event.getOffset()) < document
                    .getLineOfOffset(event.getOffset() + event.getLength());
            }
            catch (BadLocationException e)
            {
                return false;
            }
        }

        @Override
        public void documentChanged(DocumentEvent event)
        {
            if (removing && !quick)
            {
                quick = true;
                timer.restart(Math.max(QUICK_PAUSE, lastPassed + QUICK_PERIOD - scheduler.now()));
            }
            else if (!quick)
            {
                timer.restart(TYPING_PAUSE);
            }
        }
    }
}
