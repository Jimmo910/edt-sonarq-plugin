/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.RefUpdate;

/** A git repository in a folder with "main" checked out. */
public final class TestRepository implements AutoCloseable
{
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
