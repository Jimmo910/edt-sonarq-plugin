/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Files changed on the disk, by project-relative paths.
 *
 * @param written the created and the changed ones, not {@code null}
 * @param deleted the deleted ones, not {@code null}
 * @param moved the old paths of the moved ones by their new paths; they are in none of the sets, not {@code null}
 * @param structure whether some were created, deleted or moved
 */
public record FileChanges(Set<String> written, Set<String> deleted, Map<String, String> moved, boolean structure)
{
    /** Copies the collections. */
    public FileChanges
    {
        written = Set.copyOf(written);
        deleted = Set.copyOf(deleted);
        moved = Map.copyOf(moved);
    }

    /**
     * @param paths the files that existed before and have another content now, not {@code null}
     * @return the changes, never {@code null}
     */
    public static FileChanges written(String... paths)
    {
        return new FileChanges(Set.copyOf(Arrays.asList(paths)), Set.of(), Map.of(), false);
    }

    /**
     * @param paths the deleted files, not {@code null}
     * @return the changes, never {@code null}
     */
    public static FileChanges deleted(String... paths)
    {
        return new FileChanges(Set.of(), Set.copyOf(Arrays.asList(paths)), Map.of(), true);
    }

    /**
     * @return all paths, the old ones of moved files included, never {@code null}
     */
    Set<String> paths()
    {
        Set<String> paths = new HashSet<>(written);
        paths.addAll(deleted);
        paths.addAll(moved.keySet());
        paths.addAll(moved.values());
        return paths;
    }

    /**
     * Leaves out other files. For the rest a file moved to them is a deleted one, and a file moved from them a new one.
     *
     * @param wanted chooses files by their paths, not {@code null}
     * @return the changes of these files, never {@code null}
     */
    FileChanges only(Predicate<String> wanted)
    {
        Set<String> newWritten = written.stream().filter(wanted).collect(Collectors.toCollection(HashSet::new));
        Set<String> newDeleted = deleted.stream().filter(wanted).collect(Collectors.toCollection(HashSet::new));
        Map<String, String> newMoved = new HashMap<>();
        moved.forEach((path, old) ->
        {
            if (wanted.test(path) && wanted.test(old))
            {
                newMoved.put(path, old);
            }
            else if (wanted.test(path))
            {
                newWritten.add(path);
            }
            else if (wanted.test(old))
            {
                newDeleted.add(old);
            }
        });
        // Another file may have taken the place of one that was moved away.
        newDeleted.removeAll(newWritten);
        newDeleted.removeAll(newMoved.keySet());
        return new FileChanges(newWritten, newDeleted, newMoved, structure);
    }
}
