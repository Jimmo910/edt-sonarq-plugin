/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Objects;
import java.util.Optional;

import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;

/**
 * What the comparison of a working copy with its base branch depends on besides the files themselves: HEAD, the base
 * branch and the index. A comparison during which any of them changed may mix two states.
 *
 * <p>Of the index only the paths, hashes and flags count. Git writes it anew also when nothing but the remembered times
 * of the files changed.
 */
public final class GitInputs
{
    private final Path folder;

    private final String baseBranch;

    private final State state;

    private GitInputs(Path folder, String baseBranch, State state)
    {
        this.folder = folder;
        this.baseBranch = baseBranch;
        this.state = state;
    }

    /**
     * Reads the present state. Slow.
     *
     * @param projectFolder the folder of the project, not {@code null}
     * @param baseBranch the short name of the base branch, empty when it is not known, not {@code null}
     * @return the state, never {@code null}
     */
    public static GitInputs read(Path projectFolder, String baseBranch)
    {
        return new GitInputs(projectFolder, baseBranch, State.read(projectFolder, baseBranch, null));
    }

    /**
     * @return what was checked out, empty when it could not be read
     */
    public Optional<GitHead> head()
    {
        return Optional.ofNullable(state.head());
    }

    /**
     * Reads the state again. Slow only when the index was written meanwhile.
     *
     * @return whether nothing has changed
     */
    public boolean isUnchanged()
    {
        return state.equals(State.read(folder, baseBranch, state));
    }

    /**
     * The state at one moment. What cannot be read counts as absent.
     *
     * @param head what is checked out, {@code null} when it could not be read
     * @param base the commit of the base branch, or {@code null}
     * @param index the index
     */
    private record State(GitHead head, ObjectId base, Index index)
    {
        static State read(Path folder, String baseBranch, State before)
        {
            GitHead head = GitHead.read(folder).orElse(null);
            Optional<RepositoryFacts> facts = RepositoryFacts.read(folder);
            if (facts.isEmpty())
            {
                return new State(head, null, Index.ABSENT);
            }
            try (Repository repository = GitWorkingTree.open(facts.get()))
            {
                Ref base = baseBranch.isEmpty() ? null : GitWorkingTree.branch(repository, baseBranch);
                return new State(head, base != null ? base.getObjectId() : null,
                    Index.read(repository, before != null ? before.index() : Index.ABSENT));
            }
            // JGit also signals a damaged repository by unchecked exceptions.
            catch (IOException | RuntimeException e)
            {
                return new State(head, null, Index.ABSENT);
            }
        }
    }

    /**
     * The index of a working tree. Two are equal when their contents are.
     *
     * @param written when the file was written, {@code null} without a file
     * @param size the size of the file
     * @param content a hash of what is in it
     */
    private record Index(FileTime written, long size, long content)
    {
        static final Index ABSENT = new Index(null, 0, 0);

        static Index read(Repository repository, Index before) throws IOException
        {
            Path file = repository.getIndexFile().toPath();
            if (!Files.exists(file))
            {
                return ABSENT;
            }
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            boolean same = attributes.lastModifiedTime().equals(before.written()) && attributes.size() == before.size();
            return new Index(attributes.lastModifiedTime(), attributes.size(),
                same ? before.content() : hash(repository.readDirCache()));
        }

        private static long hash(DirCache index)
        {
            long hash = 1;
            for (int i = 0; i < index.getEntryCount(); i++)
            {
                DirCacheEntry entry = index.getEntry(i);
                int flags = entry.getStage() * 2 + (entry.isSkipWorkTree() ? 1 : 0);
                hash = 31 * hash + entry.getPathString().hashCode();
                hash = 31 * hash + entry.getObjectId().hashCode();
                hash = 31 * hash + entry.getRawMode();
                hash = 31 * hash + flags;
            }
            return hash;
        }

        @Override
        public boolean equals(Object other)
        {
            return other instanceof Index index && content == index.content;
        }

        @Override
        public int hashCode()
        {
            return Objects.hash(content);
        }
    }
}
