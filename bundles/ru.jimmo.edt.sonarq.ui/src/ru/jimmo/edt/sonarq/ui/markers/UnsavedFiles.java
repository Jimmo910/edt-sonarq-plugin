/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;

/**
 * The modules with unsaved changes in an open editor.
 *
 * <p>The offsets of a new marker belong to the saved text, but an editor applies them to the edited one. So the
 * markers of these files must wait, while the present ones follow the edits by themselves.
 *
 * <p>All methods may be called from any thread.
 */
public final class UnsavedFiles
{
    private static final UnsavedFiles INSTANCE = new UnsavedFiles();

    private final Set<IFile> files = ConcurrentHashMap.newKeySet();

    private final List<Consumer<IFile>> listeners = new CopyOnWriteArrayList<>();

    /** Creates an empty set, for tests. */
    UnsavedFiles()
    {
    }

    /**
     * @return the unsaved modules of the workbench, never {@code null}
     */
    public static UnsavedFiles getInstance()
    {
        return INSTANCE;
    }

    /**
     * Records the state of a file and tells the listeners when its changes were saved or dropped.
     *
     * @param file the file, not {@code null}
     * @param unsaved whether an editor has unsaved changes of it
     */
    public void update(IFile file, boolean unsaved)
    {
        if (unsaved)
        {
            files.add(file);
        }
        else if (files.remove(file))
        {
            listeners.forEach(listener -> listener.accept(file));
        }
    }

    /**
     * @param file the file, not {@code null}
     * @return whether an editor has unsaved changes of it
     */
    public boolean contains(IFile file)
    {
        return files.contains(file);
    }

    /**
     * @param project the project, not {@code null}
     * @return a copy of its files with unsaved changes, never {@code null}
     */
    public Set<IFile> of(IProject project)
    {
        return files.stream().filter(file -> project.equals(file.getProject())).collect(Collectors.toSet());
    }

    /**
     * @param listener gets a file that has no unsaved changes any more, not {@code null}
     */
    public void addListener(Consumer<IFile> listener)
    {
        listeners.add(listener);
    }

    /**
     * @param listener the listener to remove, not {@code null}
     */
    public void removeListener(Consumer<IFile> listener)
    {
        listeners.remove(listener);
    }
}
