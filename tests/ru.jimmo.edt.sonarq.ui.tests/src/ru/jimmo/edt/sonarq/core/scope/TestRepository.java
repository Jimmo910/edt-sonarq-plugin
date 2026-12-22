/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.RefUpdate;

/** A git repository in a folder with "main" checked out. */
public final class TestRepository implements AutoCloseable
{
    private static final int CHECKSUM = 20;

    /** The bytes of an index entry before its flags. */
    private static final int ENTRY_INFO = 60;

    private static final int EXTENDED = 0x4000;

    private static final int SKIP_WORKTREE = 0x4000;

    private final Path root;

    private final Git git;

    /**
     * @param root the folder, created when needed
     */
    public TestRepository(Path root) throws IOException, GitAPIException
    {
        this.root = Files.createDirectories(root);
        this.git = Git.init().setDirectory(root.toFile()).setInitialBranch("main").call();
    }

    /** Returns the working tree root. */
    public Path root()
    {
        return root;
    }

    /** Returns the JGit API for what has no method here. */
    public Git git()
    {
        return git;
    }

    /** Writes a file without staging it. */
    public void write(String path, String text) throws IOException
    {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    /** Stages everything, deletions included. */
    public void stageAll() throws GitAPIException
    {
        git.add().addFilepattern(".").call();
        git.add().addFilepattern(".").setUpdate(true).call();
    }

    /** Leaves files out of the working tree as a sparse checkout does. JGit cannot set the flag, so it is done here. */
    public void leaveOut(Set<String> paths) throws IOException
    {
        Path index = root.resolve(".git/index");
        ByteBuffer old = ByteBuffer.wrap(Files.readAllBytes(index));
        int end = old.capacity() - CHECKSUM;
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(content))
        {
            output.writeInt(old.getInt());
            old.getInt();
            output.writeInt(3);
            int count = old.getInt();
            output.writeInt(count);
            for (int i = 0; i < count; i++)
            {
                byte[] info = new byte[ENTRY_INFO];
                old.get(info);
                short flags = old.getShort();
                byte[] name = new byte[flags & 0xFFF];
                old.get(name);
                old.position(old.position() + padding(ENTRY_INFO + 2 + name.length));
                boolean skipped = paths.contains(new String(name, StandardCharsets.UTF_8));
                output.write(info);
                output.writeShort(skipped ? flags | EXTENDED : flags);
                if (skipped)
                {
                    output.writeShort(SKIP_WORKTREE);
                }
                output.write(name);
                output.write(new byte[padding(ENTRY_INFO + (skipped ? 4 : 2) + name.length)]);
            }
            output.write(old.array(), old.position(), end - old.position());
            output.write(Constants.newMessageDigest().digest(content.toByteArray()));
        }
        Files.write(index, content.toByteArray());
        for (String path : paths)
        {
            Files.delete(root.resolve(path));
        }
    }

    /** An entry ends with 1 to 8 zero bytes, so that its length is a multiple of 8. */
    private static int padding(int length)
    {
        return 8 - length % 8;
    }

    /** Commits everything and returns the hash. */
    public String commit() throws GitAPIException
    {
        stageAll();
        return git.commit().setMessage("change").setSign(Boolean.FALSE).setAuthor("test", "test@example.com")
            .setCommitter("test", "test@example.com").call().getName();
    }

    /** Creates a branch at HEAD and checks it out. */
    public void branch(String name) throws GitAPIException
    {
        git.checkout().setCreateBranch(true).setName(name).call();
    }

    /** Checks out an existing branch or a commit. */
    public void checkout(String name) throws GitAPIException
    {
        git.checkout().setName(name).call();
    }

    /** Points a branch of "origin" to a commit. */
    public void remoteBranch(String name, String commit) throws IOException
    {
        RefUpdate update = git.getRepository().updateRef("refs/remotes/origin/" + name);
        update.setNewObjectId(ObjectId.fromString(commit));
        update.forceUpdate();
    }

    @Override
    public void close()
    {
        git.close();
    }
}
