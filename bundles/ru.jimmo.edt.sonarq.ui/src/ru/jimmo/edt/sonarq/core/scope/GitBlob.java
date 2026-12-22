/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;

import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;

/**
 * The text of a file at a commit of the local repository.
 *
 * @param state whether there is a text, not {@code null}
 * @param text the text, not {@code null} only for {@link State#PRESENT}
 */
public record GitBlob(State state, String text)
{
    /** Whether there is a text. */
    public enum State
    {
        /** The text is known. */
        PRESENT,
        /** The commit has no such file. */
        ABSENT,
        /** The commit is not in the repository, as in a shallow clone, or the file is not a UTF-8 text. */
        UNAVAILABLE
    }

    private static final GitBlob NO_FILE = new GitBlob(State.ABSENT, null);

    private static final GitBlob UNREADABLE = new GitBlob(State.UNAVAILABLE, null);

    /** What git keeps instead of a file that is stored in LFS. */
    private static final String LFS_POINTER = "version https://git-lfs."; //$NON-NLS-1$

    private static final int LARGEST = 64 << 20;

    /**
     * Reads a file.
     *
     * @param facts the repository, not {@code null}
     * @param revision the full commit hash, not {@code null}
     * @param path the {@code /}-separated path from the root of the repository, not {@code null}
     * @return the text or why there is none, never {@code null}
     */
    public static GitBlob read(RepositoryFacts facts, String revision, String path)
    {
        if (!ObjectId.isId(revision))
        {
            return UNREADABLE;
        }
        try (Repository repository = GitWorkingTree.open(facts); RevWalk commits = new RevWalk(repository))
        {
            RevTree tree = commits.parseCommit(ObjectId.fromString(revision)).getTree();
            try (TreeWalk file = TreeWalk.forPath(repository, path, tree))
            {
                if (file == null)
                {
                    return NO_FILE;
                }
                if ((file.getRawMode(0) & FileMode.TYPE_MASK) != FileMode.TYPE_FILE)
                {
                    return UNREADABLE;
                }
                String text = decode(repository.open(file.getObjectId(0)).getBytes(LARGEST));
                return text.startsWith(LFS_POINTER) ? UNREADABLE : new GitBlob(State.PRESENT, text);
            }
        }
        // JGit also signals a damaged repository and a too large file by unchecked exceptions.
        catch (IOException | RuntimeException e)
        {
            return UNREADABLE;
        }
    }

    /** Fails on anything that is not UTF-8 instead of replacing it. */
    private static String decode(byte[] bytes) throws CharacterCodingException
    {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }
}
