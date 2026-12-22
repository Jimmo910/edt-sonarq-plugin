/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;

/**
 * Opens the repository of a working tree. A linked worktree is opened as the shared repository with the root and
 * the index of the worktree, because JGit 6 does not know linked worktrees; so HEAD is read here as well.
 */
final class GitWorkingTree
{
    private static final String SYMBOLIC = "ref:"; //$NON-NLS-1$

    private static final String INDEX = "index"; //$NON-NLS-1$

    private GitWorkingTree()
    {
    }

    static Repository open(RepositoryFacts facts) throws IOException
    {
        return new FileRepositoryBuilder().setGitDir(facts.commonDir().toFile())
            .setWorkTree(facts.root().toFile())
            .setIndexFile(facts.gitDir().resolve(INDEX).toFile())
            .build();
    }

    /**
     * @param facts the working tree, not {@code null}
     * @param repository its open repository, not {@code null}
     * @return the checked-out commit, or {@code null} when there is none yet
     * @throws IOException when it cannot be read
     */
    static ObjectId head(RepositoryFacts facts, Repository repository) throws IOException
    {
        Path file = facts.gitDir().resolve(Constants.HEAD);
        String content = Files.readString(file).trim();
        if (!content.startsWith(SYMBOLIC))
        {
            return ObjectId.isId(content) ? ObjectId.fromString(content) : null;
        }
        Ref ref = repository.exactRef(content.substring(SYMBOLIC.length()).trim());
        return ref != null ? ref.getObjectId() : null;
    }

    /**
     * @param facts the working tree, not {@code null}
     * @return the short name of the checked-out branch, or {@code null} for a detached HEAD
     * @throws IOException when it cannot be read
     */
    static String currentBranch(RepositoryFacts facts) throws IOException
    {
        String content = Files.readString(facts.gitDir().resolve(Constants.HEAD)).trim();
        String target = content.startsWith(SYMBOLIC) ? content.substring(SYMBOLIC.length()).trim() : ""; //$NON-NLS-1$
        return target.startsWith(Constants.R_HEADS) ? target.substring(Constants.R_HEADS.length()) : null;
    }

    /**
     * Finds a branch, as the remote has it if possible: the local copy of a base branch is often outdated.
     *
     * @param repository the open repository, not {@code null}
     * @param branch the short branch name, not {@code null}
     * @return the branch, or {@code null} when there is none
     * @throws IOException when it cannot be read
     */
    static Ref branch(Repository repository, String branch) throws IOException
    {
        for (String prefix : List.of(Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME + '/', Constants.R_HEADS))
        {
            Ref ref = repository.exactRef(prefix + branch);
            if (ref != null && ref.getObjectId() != null)
            {
                return ref;
            }
        }
        return null;
    }
}
