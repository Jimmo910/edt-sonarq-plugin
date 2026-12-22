/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.eclipse.jgit.api.errors.CanceledException;
import org.eclipse.jgit.diff.ContentSource;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.RenameDetector;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.filter.PathFilterGroup;
import org.eclipse.jgit.util.io.NullOutputStream;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;
import ru.jimmo.edt.sonarq.core.scope.LocalChange.Kind;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges.Problem;

/** Finds the files of a workspace project the user changed: committed on the branch or not, staged or not. */
public final class GitLocalChanges
{
    private GitLocalChanges()
    {
    }

    /**
     * Compares the working copy of a project with the merge base of HEAD and the base branch.
     *
     * @param projectFolder the folder of the project, not {@code null}
     * @param baseBranch the short name of the base branch, looked up at "origin" first, not {@code null}
     * @param unsavedPaths the project-relative paths of files with unsaved changes, not {@code null}
     * @return the changes or why they are not known, never {@code null}
     */
    public static LocalChanges find(Path projectFolder, String baseBranch, Set<String> unsavedPaths)
    {
        Optional<RepositoryFacts> facts = RepositoryFacts.read(projectFolder);
        if (facts.isEmpty())
        {
            return LocalChanges.unknown(Problem.NO_REPOSITORY);
        }
        try (Repository repository = GitWorkingTree.open(facts.get()); RevWalk commits = new RevWalk(repository))
        {
            ObjectId head = GitWorkingTree.head(facts.get(), repository);
            if (head == null)
            {
                return LocalChanges.unknown(Problem.NO_COMMITS);
            }
            Ref base = baseBranch.isEmpty() ? null : GitWorkingTree.branch(repository, baseBranch);
            if (base == null)
            {
                return LocalChanges.unknown(Problem.NO_BASE_BRANCH);
            }
            commits.setRetainBody(false);
            commits.setRevFilter(RevFilter.MERGE_BASE);
            commits.markStart(commits.parseCommit(head));
            commits.markStart(commits.parseCommit(base.getObjectId()));
            RevCommit mergeBase = commits.next();
            if (mergeBase == null)
            {
                boolean shallow = !commits.getObjectReader().getShallowCommits().isEmpty();
                return LocalChanges.unknown(shallow ? Problem.SHALLOW_CLONE : Problem.NO_MERGE_BASE);
            }
            Map<String, LocalChange> files =
                changes(repository, mergeBase.getTree(), facts.get().prefix());
            unsavedPaths.forEach(path -> files.putIfAbsent(path, new LocalChange(path, Kind.MODIFIED, path)));
            return new LocalChanges(null, mergeBase.getName(), files);
        }
        // JGit also signals a damaged repository by unchecked exceptions.
        catch (IOException | RuntimeException e)
        {
            return LocalChanges.unknown(Problem.UNREADABLE);
        }
    }

    private static Map<String, LocalChange> changes(Repository repository, RevTree base, String prefix)
        throws IOException
    {
        Map<String, Kind> kinds = WorkingTreeWalk.compare(repository, base, prefix);
        Map<String, String> oldPaths = renames(repository, base, kinds);
        Set<String> moved = new HashSet<>(oldPaths.values());
        int skip = prefix.isEmpty() ? 0 : prefix.length() + 1;
        Map<String, LocalChange> files = new TreeMap<>();
        kinds.forEach((path, kind) ->
        {
            String name = path.substring(skip);
            String oldPath = oldPaths.get(path);
            if (oldPath != null)
            {
                files.put(name, new LocalChange(name, Kind.RENAMED, oldPath.substring(skip)));
            }
            else if (!moved.contains(path))
            {
                files.put(name, new LocalChange(name, kind, kind == Kind.ADDED ? null : name));
            }
        });
        return files;
    }

    /** Compares only added files with deleted ones, so few contents are read. Returns old paths by new ones. */
    private static Map<String, String> renames(Repository repository, RevTree base, Map<String, Kind> kinds)
        throws IOException
    {
        List<String> candidates = new ArrayList<>();
        kinds.forEach((path, kind) ->
        {
            if (kind != Kind.MODIFIED)
            {
                candidates.add(path);
            }
        });
        Map<String, String> oldPaths = new TreeMap<>();
        if (!kinds.containsValue(Kind.ADDED) || !kinds.containsValue(Kind.DELETED))
        {
            return oldPaths;
        }
        try (ObjectReader reader = repository.newObjectReader();
            DiffFormatter formatter = new DiffFormatter(NullOutputStream.INSTANCE))
        {
            formatter.setRepository(repository);
            formatter.setPathFilter(PathFilterGroup.createFromStrings(candidates));
            RenameDetector detector = new RenameDetector(repository);
            detector.addAll(formatter.scan(new CanonicalTreeParser(null, reader, base),
                new FileTreeIterator(repository)));
            // The formatter itself looks for new contents only among git objects, where files on disk are missing.
            ContentSource.Pair contents = new ContentSource.Pair(ContentSource.create(reader),
                ContentSource.create(new FileTreeIterator(repository)));
            for (DiffEntry entry : detector.compute(contents, NullProgressMonitor.INSTANCE))
            {
                if (entry.getChangeType() == DiffEntry.ChangeType.RENAME)
                {
                    oldPaths.put(entry.getNewPath(), entry.getOldPath());
                }
            }
        }
        catch (CanceledException e)
        {
            // Only a progress monitor can cancel, and there is none.
            throw new IllegalStateException(e);
        }
        return oldPaths;
    }
}
