/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;

/**
 * What is checked out in a working tree. Reading it opens two small files, so it may be done often.
 *
 * @param branch the short name of the branch, or {@code null} for a detached HEAD and outside git
 * @param commit the commit, or {@code null} when nothing is committed yet and outside git
 */
public record GitHead(String branch, String commit)
{
    /** The state of a folder that is not in a git working tree. */
    public static final GitHead NONE = new GitHead(null, null);

    /**
     * Reads the state of a working tree.
     *
     * @param projectFolder the folder of the project, not {@code null}
     * @return the state, {@link #NONE} outside git; empty when it cannot be read now
     */
    public static Optional<GitHead> read(Path projectFolder)
    {
        Optional<RepositoryFacts> facts = RepositoryFacts.read(projectFolder);
        if (facts.isEmpty())
        {
            return Optional.of(NONE);
        }
        try (Repository repository = GitWorkingTree.open(facts.get()))
        {
            ObjectId commit = GitWorkingTree.head(facts.get(), repository);
            return Optional.of(new GitHead(GitWorkingTree.currentBranch(facts.get()),
                commit != null ? commit.getName() : null));
        }
        // JGit also signals a damaged repository by unchecked exceptions.
        catch (IOException | RuntimeException e)
        {
            return Optional.empty();
        }
    }

    /**
     * Tells whether another state is the same branch, possibly with other commits, or the same detached commit.
     *
     * @param other the other state, not {@code null}
     * @return {@code false} when something else was checked out
     */
    public boolean isSameCheckout(GitHead other)
    {
        return Objects.equals(branch, other.branch) && (branch != null || Objects.equals(commit, other.commit));
    }
}
