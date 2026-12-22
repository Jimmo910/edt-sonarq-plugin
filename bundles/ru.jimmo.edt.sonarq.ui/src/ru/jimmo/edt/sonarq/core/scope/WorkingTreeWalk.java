/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.AndTreeFilter;
import org.eclipse.jgit.treewalk.filter.IndexDiffFilter;
import org.eclipse.jgit.treewalk.filter.PathFilter;
import org.eclipse.jgit.treewalk.filter.TreeFilter;

import ru.jimmo.edt.sonarq.core.scope.LocalChange.Kind;

/**
 * Compares the files on disk with a commit.
 *
 * <p>One walk over three trees: the commit, the index and the disk. A file whose size and time match the index is
 * known by the hash in the index and is not read, which keeps tens of thousands of files fast; ignored folders are
 * not entered. {@code IndexDiff} does the same walk, but its sets do not tell a file whose staged change was undone
 * on disk from a changed one.
 */
final class WorkingTreeWalk
{
    private static final int COMMIT = 0;

    private static final int INDEX = 1;

    private static final int DISK = 2;

    private WorkingTreeWalk()
    {
    }

    /**
     * @param repository the repository, not {@code null}
     * @param commit the tree of the commit, not {@code null}
     * @param prefix the folder to compare, empty for the whole working tree, not {@code null}
     * @return the added, modified and deleted files by path from the root, never {@code null}
     * @throws IOException when the repository or the folder cannot be read
     */
    static Map<String, Kind> compare(Repository repository, RevTree commit, String prefix) throws IOException
    {
        Map<String, Kind> changes = new HashMap<>();
        try (TreeWalk walk = new TreeWalk(repository))
        {
            walk.setRecursive(true);
            walk.addTree(commit);
            walk.addTree(new DirCacheIterator(repository.readDirCache()));
            FileTreeIterator disk = new FileTreeIterator(repository);
            walk.addTree(disk);
            disk.setDirCacheIterator(walk, INDEX);
            TreeFilter differs = new IndexDiffFilter(INDEX, DISK);
            walk.setFilter(
                prefix.isEmpty() ? differs : AndTreeFilter.create(PathFilter.create(prefix), differs));
            while (walk.next())
            {
                Kind kind = kindOf(walk);
                if (kind != null)
                {
                    changes.putIfAbsent(walk.getPathString(), kind);
                }
            }
        }
        return changes;
    }

    /** Returns {@code null} for a file that is the same as in the commit. */
    private static Kind kindOf(TreeWalk walk) throws IOException
    {
        if (isSubmodule(walk, COMMIT) || isSubmodule(walk, INDEX) || isSubmodule(walk, DISK))
        {
            return null;
        }
        boolean committed = walk.getRawMode(COMMIT) != FileMode.TYPE_MISSING;
        boolean onDisk = walk.getRawMode(DISK) != FileMode.TYPE_MISSING;
        DirCacheIterator index = walk.getTree(INDEX, DirCacheIterator.class);
        DirCacheEntry entry = index != null ? index.getDirCacheEntry() : null;
        if (onDisk && entry != null && entry.getStage() != DirCacheEntry.STAGE_0)
        {
            // In conflict: no hash in the index is that of the file.
            return committed ? Kind.MODIFIED : Kind.ADDED;
        }
        if (!onDisk && entry != null && entry.isSkipWorkTree())
        {
            // A sparse checkout leaves the file out on purpose; the index has its content.
            return comparedWithCommit(walk, committed, INDEX);
        }
        if (!onDisk)
        {
            return committed ? Kind.DELETED : null;
        }
        if (committed && entry != null && walk.idEqual(COMMIT, INDEX))
        {
            // Unlike a comparison of hashes, this treats line endings as git does.
            return disk(walk).isModified(entry, true, walk.getObjectReader()) ? Kind.MODIFIED : null;
        }
        return comparedWithCommit(walk, committed, DISK);
    }

    private static FileTreeIterator disk(TreeWalk walk)
    {
        return walk.getTree(DISK, FileTreeIterator.class);
    }

    private static Kind comparedWithCommit(TreeWalk walk, boolean committed, int tree)
    {
        if (!committed)
        {
            return Kind.ADDED;
        }
        return walk.idEqual(COMMIT, tree) ? null : Kind.MODIFIED;
    }

    private static boolean isSubmodule(TreeWalk walk, int tree)
    {
        return (walk.getRawMode(tree) & FileMode.TYPE_MASK) == FileMode.TYPE_GITLINK;
    }
}
