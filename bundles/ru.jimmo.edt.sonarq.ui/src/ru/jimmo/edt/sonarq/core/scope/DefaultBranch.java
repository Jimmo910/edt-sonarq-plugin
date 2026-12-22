/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;

/** Finds the main branch of a repository when nobody named the base branch. */
public final class DefaultBranch
{
    private static final String ORIGIN = Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME + '/';

    private static final List<String> USUAL_NAMES = List.of("main", "master"); //$NON-NLS-1$ //$NON-NLS-2$

    private DefaultBranch()
    {
    }

    /**
     * Takes the default branch of "origin" as it was when the repository was cloned, else a branch with a usual name.
     *
     * @param projectFolder the folder of the project, not {@code null}
     * @return the short name of the branch, empty when there is none or outside git
     */
    public static Optional<String> find(Path projectFolder)
    {
        Optional<RepositoryFacts> facts = RepositoryFacts.read(projectFolder);
        if (facts.isEmpty())
        {
            return Optional.empty();
        }
        try (Repository repository = GitWorkingTree.open(facts.get()))
        {
            Ref remoteHead = repository.exactRef(ORIGIN + Constants.HEAD);
            if (remoteHead != null && remoteHead.isSymbolic() && remoteHead.getTarget().getName().startsWith(ORIGIN))
            {
                return Optional.of(remoteHead.getTarget().getName().substring(ORIGIN.length()));
            }
            for (String name : USUAL_NAMES)
            {
                if (GitWorkingTree.branch(repository, name) != null)
                {
                    return Optional.of(name);
                }
            }
            return Optional.empty();
        }
        // JGit also signals a damaged repository by unchecked exceptions.
        catch (IOException | RuntimeException e)
        {
            return Optional.empty();
        }
    }
}
