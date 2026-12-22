/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.scope.LocalChange;
import ru.jimmo.edt.sonarq.core.scope.LocalChange.Kind;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges;

/**
 * The modules changed in this session. They are "my changes" while git cannot tell them, and they are collected all the
 * time, so that a later failure of git does not lose them.
 *
 * <p>A module saved in an editor was changed by the user. Files written otherwise may come from a checkout or from an
 * update from the infobase, so they are added only when git cannot tell whether they count.
 *
 * <p>Must be used on the lane of the session.
 */
final class SessionEdits
{
    private final Map<String, LocalChange> edits = new HashMap<>();

    /** The paths of {@link #edits} no editor saved. */
    private final Set<String> onlyOnDisk = new HashSet<>();

    /** What changed on the disk since git was asked last. */
    private final Map<String, LocalChange> undecided = new HashMap<>();

    /** Whether git was asked and could not tell the changes. */
    private boolean withoutGit;

    /** Whether something else was checked out since git was asked last, so that the files on the disk are its own. */
    private boolean checkedOut;

    /**
     * @return the changes of this session by path, never {@code null}
     */
    Map<String, LocalChange> all()
    {
        return Collections.unmodifiableMap(edits);
    }

    /**
     * @param path the project-relative path, not {@code null}
     * @return how a file changed since git was asked last, or {@code null} when it did not
     */
    LocalChange undecided(String path)
    {
        return undecided.get(path);
    }

    /**
     * @param path the project-relative path, not {@code null}
     * @return whether the user saved the file in an editor, and it was not written by something else only
     */
    boolean isSavedInEditor(String path)
    {
        return edits.containsKey(path) && !onlyOnDisk.contains(path);
    }

    /**
     * Records that the user saved a module in an editor.
     *
     * @param path the project-relative path, not {@code null}
     */
    void saved(String path)
    {
        write(edits, path);
        onlyOnDisk.remove(path);
    }

    /**
     * Records files changed on the disk.
     *
     * @param changes the changed modules, not {@code null}
     */
    void changedOnDisk(FileChanges changes)
    {
        apply(changes, undecided, true);
        Set<String> before = Set.copyOf(edits.keySet());
        apply(changes, edits, withoutGit);
        changes.moved().forEach((path, old) ->
        {
            if (edits.containsKey(path) && (!before.contains(old) || onlyOnDisk.contains(old)))
            {
                onlyOnDisk.add(path);
            }
        });
        edits.keySet().stream().filter(path -> !before.contains(path) && !changes.moved().containsKey(path))
            .forEach(onlyOnDisk::add);
        onlyOnDisk.retainAll(edits.keySet());
    }

    /**
     * Takes what git told.
     *
     * @param changes the changes or why they are not known, not {@code null}
     * @param meanwhile the files changed while it was asked, which it may have missed, not {@code null}
     */
    void gitTold(LocalChanges changes, Set<String> meanwhile)
    {
        withoutGit = !changes.isKnown();
        if (withoutGit && !checkedOut)
        {
            undecided.forEach((path, change) ->
            {
                if (edits.putIfAbsent(path, change) == null)
                {
                    onlyOnDisk.add(path);
                }
            });
        }
        for (LocalChange change : changes.files().values())
        {
            LocalChange old = change.kind() == Kind.RENAMED ? edits.get(change.oldPath()) : null;
            if (old != null && old.kind() == Kind.DELETED)
            {
                edits.remove(change.oldPath());
                edits.put(change.path(), change);
            }
        }
        undecided.keySet().retainAll(meanwhile);
        checkedOut = false;
    }

    /** Forgets what may have been written by a checkout. What the user saved in an editor stays. */
    void checkoutChanged()
    {
        edits.keySet().removeAll(onlyOnDisk);
        onlyOnDisk.clear();
        undecided.clear();
        checkedOut = true;
        withoutGit = false;
    }

    /** Git is asked anew because of another binding; until it answers nothing is known. */
    void askAgain()
    {
        withoutGit = false;
    }

    /**
     * @param changes the changed files
     * @param target the map to update
     * @param all whether to add files that are not in the map
     */
    private static void apply(FileChanges changes, Map<String, LocalChange> target, boolean all)
    {
        Map<String, LocalChange> moved = new HashMap<>();
        changes.moved().forEach((path, old) ->
        {
            LocalChange before = target.get(old);
            if (all || before != null)
            {
                String origin = originOf(before, old);
                moved.put(path, new LocalChange(path, origin.equals(path) ? Kind.MODIFIED : Kind.RENAMED, origin));
            }
        });
        target.keySet().removeAll(changes.moved().values());
        target.putAll(moved);
        for (String path : List.copyOf(changes.deleted()))
        {
            LocalChange before = target.get(path);
            if (all || before != null)
            {
                target.remove(path);
                String origin = originOf(before, path);
                target.putIfAbsent(origin, new LocalChange(origin, Kind.DELETED, origin));
            }
        }
        changes.written().stream().filter(path -> all || target.containsKey(path))
            .forEach(path -> write(target, path));
    }

    /** The path the file had at first. */
    private static String originOf(LocalChange change, String path)
    {
        return change != null && change.kind() == Kind.RENAMED ? change.oldPath() : path;
    }

    private static void write(Map<String, LocalChange> target, String path)
    {
        LocalChange before = target.get(path);
        if (before == null || before.kind() == Kind.DELETED)
        {
            target.put(path, new LocalChange(path, Kind.MODIFIED, path));
        }
    }
}
