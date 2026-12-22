/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.eclipse.core.resources.IFile;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IPropertyListener;
import org.eclipse.ui.texteditor.ITextEditor;

/**
 * The modules open in text editors, including those in pages of multi-page editors.
 *
 * <p>{@link WorkbenchEditors} tells it what happens in the workbench. Must be used in the UI thread.
 */
public final class OpenEditors
{
    private static final OpenEditors INSTANCE = new OpenEditors(TextEditorDocument::of);

    private final Function<ITextEditor, EditorDocument> documents;

    private final List<Listener> listeners = new ArrayList<>();

    /** The text editors seen so far in every part of the workbench. */
    private final Map<Object, Map<ITextEditor, Entry>> parts = new IdentityHashMap<>();

    /**
     * @param documents gives the module an editor shows now, or {@code null}, not {@code null}
     */
    OpenEditors(Function<ITextEditor, EditorDocument> documents)
    {
        this.documents = documents;
    }

    /**
     * @return the open editors of the workbench, never {@code null}
     */
    public static OpenEditors getInstance()
    {
        return INSTANCE;
    }

    /**
     * Adds a listener and tells it about all modules open now.
     *
     * @param listener the listener, not {@code null}
     */
    public void addListener(Listener listener)
    {
        listeners.add(listener);
        documents().forEach(listener::opened);
    }

    /**
     * Removes a listener without telling it that the modules are closed.
     *
     * @param listener the listener, not {@code null}
     */
    public void removeListener(Listener listener)
    {
        listeners.remove(listener);
    }

    /**
     * @param file the file, not {@code null}
     * @return its open module, or {@code null} when it is not open
     */
    public EditorDocument find(IFile file)
    {
        return documents().stream().filter(document -> file.equals(document.file())).findFirst().orElse(null);
    }

    /**
     * @param file the file, not {@code null}
     * @return whether any of its editors has unsaved changes
     */
    boolean isUnsaved(IFile file)
    {
        return documents().stream().anyMatch(document -> file.equals(document.file()) && document.isDirty());
    }

    /**
     * Records that a part shows a text editor. May be called repeatedly.
     *
     * @param part the part of the workbench, not {@code null}
     * @param editor the text editor, the part itself or one of its pages, not {@code null}
     */
    void shown(Object part, ITextEditor editor)
    {
        parts.computeIfAbsent(part, key -> new HashMap<>())
            .computeIfAbsent(editor, Entry::new).refresh();
    }

    /**
     * Records that a part was closed, with all its pages.
     *
     * @param part the part, not {@code null}
     */
    void closed(Object part)
    {
        Map<ITextEditor, Entry> entries = parts.remove(part);
        if (entries != null)
        {
            entries.values().forEach(Entry::close);
        }
    }

    /** Forgets all editors. */
    void clear()
    {
        List.copyOf(parts.keySet()).forEach(this::closed);
    }

    private List<EditorDocument> documents()
    {
        return parts.values().stream().flatMap(entries -> entries.values().stream())
            .map(entry -> entry.document).filter(Objects::nonNull).toList();
    }

    /** Gets told about modules opened and closed in text editors, in the UI thread. */
    public interface Listener
    {
        /**
         * @param editor the opened module, not {@code null}. An editor that switches to another file closes the old
         *     module and opens a new one
         */
        void opened(EditorDocument editor);

        /**
         * @param editor the closed module, the same object as in {@link #opened}, not {@code null}
         */
        void closed(EditorDocument editor);

        /**
         * @param editor the module that got unsaved changes or was saved, not {@code null}
         */
        void dirtyChanged(EditorDocument editor);
    }

    /** One text editor and the module it shows. */
    private final class Entry implements IPropertyListener
    {
        private final ITextEditor editor;

        private EditorDocument document;

        Entry(ITextEditor editor)
        {
            this.editor = editor;
            editor.addPropertyListener(this);
        }

        void refresh()
        {
            EditorDocument current = documents.apply(editor);
            if (Objects.equals(document, current))
            {
                return;
            }
            closeDocument();
            document = current;
            if (current != null)
            {
                List.copyOf(listeners).forEach(listener -> listener.opened(current));
            }
        }

        void close()
        {
            editor.removePropertyListener(this);
            closeDocument();
        }

        private void closeDocument()
        {
            EditorDocument closed = document;
            document = null;
            if (closed != null)
            {
                List.copyOf(listeners).forEach(listener -> listener.closed(closed));
            }
        }

        @Override
        public void propertyChanged(Object source, int property)
        {
            if (property == IEditorPart.PROP_INPUT)
            {
                refresh();
            }
            else if (property == IEditorPart.PROP_DIRTY && document != null)
            {
                EditorDocument changed = document;
                List.copyOf(listeners).forEach(listener -> listener.dirtyChanged(changed));
            }
        }
    }
}
