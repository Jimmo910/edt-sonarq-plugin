/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import ru.jimmo.edt.sonarq.ui.markers.UnsavedFiles;

/** Tells {@link UnsavedFiles}, which may be asked from any thread, about the unsaved changes in the editors. */
final class UnsavedFilesTracker implements OpenEditors.Listener
{
    private final OpenEditors editors;

    private final UnsavedFiles unsaved;

    /**
     * @param editors the open editors, not {@code null}
     * @param unsaved the files to keep up to date, not {@code null}
     */
    UnsavedFilesTracker(OpenEditors editors, UnsavedFiles unsaved)
    {
        this.editors = editors;
        this.unsaved = unsaved;
    }

    @Override
    public void opened(EditorDocument editor)
    {
        update(editor);
    }

    @Override
    public void closed(EditorDocument editor)
    {
        update(editor);
    }

    @Override
    public void dirtyChanged(EditorDocument editor)
    {
        update(editor);
    }

    private void update(EditorDocument editor)
    {
        unsaved.update(editor.file(), editors.isUnsaved(editor.file()));
    }
}
