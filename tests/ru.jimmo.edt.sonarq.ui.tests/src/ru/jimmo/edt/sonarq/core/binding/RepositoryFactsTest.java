/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.StoredConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;

/** Tests for {@link RepositoryFacts}. */
public class RepositoryFactsTest
{
    private static final String ORIGIN = "ssh://git@git.example.org:36287/group/sub/trade.git";

    private Path temp;

    @Before
    public void setUp() throws IOException
    {
        temp = Files.createTempDirectory("sonarq-facts-test").toRealPath();
    }

    @After
    public void tearDown()
    {
        TempDirectories.delete(temp);
    }

    /** Creates a repository with a commit on "main" and remotes given as name, URL pairs. */
    private Path repository(String folder, String... remotes) throws Exception
    {
        Path root = Files.createDirectories(temp.resolve(folder));
        try (Git git = Git.init().setDirectory(root.toFile()).setInitialBranch("main").call())
        {
            git.commit().setAllowEmpty(true).setMessage("init").setSign(Boolean.FALSE)
                .setAuthor("test", "test@example.com").setCommitter("test", "test@example.com").call();
            StoredConfig config = git.getRepository().getConfig();
            for (int i = 0; i < remotes.length; i += 2)
            {
                config.setString("remote", remotes[i], "url", remotes[i + 1]);
            }
            config.save();
        }
        return root;
    }

    private static RepositoryFacts read(Path folder)
    {
        return RepositoryFacts.read(folder).orElseThrow();
    }

    @Test
    public void aProjectAtTheRootHasAnEmptyPrefix() throws Exception
    {
        Path root = repository("work", "origin", ORIGIN);
        RepositoryFacts facts = read(root);
        assertEquals(root, facts.root());
        assertEquals("", facts.prefix());
        assertEquals(List.of("group/sub/trade"), facts.remotePaths());
        assertEquals(List.of("trade"), facts.repositoryNames());
    }

    @Test
    public void aProjectInASubfolderHasItsPathAsPrefix() throws Exception
    {
        Path root = repository("work", "origin", ORIGIN);
        assertEquals("conf/trade", read(Files.createDirectories(root.resolve("conf/trade"))).prefix());
    }

    @Test
    public void cyrillicFoldersAreKept() throws Exception
    {
        Path root = repository("Работа", "origin", ORIGIN);
        assertEquals("Расширения/Торг",
            read(Files.createDirectories(root.resolve("Расширения/Торг"))).prefix());
    }

    @Test
    public void originComesFirst() throws Exception
    {
        Path root = repository("work", "backup", "https://mirror.example.org/copies/trade-copy.git", "origin", ORIGIN);
        RepositoryFacts facts = read(root);
        assertEquals(List.of("group/sub/trade", "copies/trade-copy"), facts.remotePaths());
        assertEquals(List.of("trade", "trade-copy"), facts.repositoryNames());
    }

    @Test
    public void withoutRemotesTheFolderGivesTheName() throws Exception
    {
        RepositoryFacts facts = read(repository("Trade"));
        assertEquals(List.of(), facts.remotePaths());
        assertEquals(List.of("Trade"), facts.repositoryNames());
    }

    @Test
    public void aFolderOutsideGitHasNoFacts()
    {
        assertEquals(Optional.empty(), RepositoryFacts.read(temp));
        assertEquals(Optional.empty(), RepositoryFacts.read(temp.resolve("missing")));
    }

    /** JGit cannot add a worktree, so its files are written the way git does it. */
    private Path worktree(Path main, String folder) throws IOException
    {
        Path worktree = Files.createDirectories(temp.resolve(folder));
        Path gitDir = Files.createDirectories(main.resolve(".git/worktrees").resolve(folder));
        Files.writeString(gitDir.resolve("HEAD"), "ref: refs/heads/feature\n");
        Files.writeString(gitDir.resolve("commondir"), "../..\n");
        Files.writeString(gitDir.resolve("gitdir"), worktree.resolve(".git") + "\n");
        Files.writeString(worktree.resolve(".git"), "gitdir: " + gitDir + "\n");
        return worktree;
    }

    @Test
    public void aLinkedWorktreeHasItsOwnRootAndTheSharedRemotes() throws Exception
    {
        Path worktree = worktree(repository("main-tree", "origin", ORIGIN), "feature-tree");
        RepositoryFacts facts = read(Files.createDirectories(worktree.resolve("conf")));
        assertEquals(worktree, facts.root());
        assertEquals("conf", facts.prefix());
        assertEquals(List.of("trade"), facts.repositoryNames());
        assertEquals(List.of("main"), facts.localBranches());
    }

    @Test
    public void aWorktreeWithoutRemotesIsNamedAfterTheMainFolder() throws Exception
    {
        assertEquals(List.of("main-tree"), read(worktree(repository("main-tree"), "feature-tree")).repositoryNames());
    }

    @Test
    public void aSubmoduleIsARepositoryOfItsOwn() throws Exception
    {
        Path outer = repository("outer", "origin", "git@git.example.org:group/outer.git");
        Path inner = repository("inner", "origin", "git@git.example.org:group/inner.git");
        Path module = Files.createDirectories(outer.resolve("libs/inner"));
        Files.createDirectories(outer.resolve(".git/modules"));
        Files.move(inner.resolve(".git"), outer.resolve(".git/modules/inner"));
        Files.writeString(module.resolve(".git"), "gitdir: ../../.git/modules/inner\n");

        RepositoryFacts facts = read(Files.createDirectories(module.resolve("conf")));

        assertEquals(module, facts.root());
        assertEquals("conf", facts.prefix());
        assertEquals(List.of("group/inner"), facts.remotePaths());
    }

    @Test
    public void aBrokenLinkDoesNotFallBackToTheOuterRepository() throws Exception
    {
        Path outer = repository("outer", "origin", ORIGIN);
        Path module = Files.createDirectories(outer.resolve("libs/inner"));
        Files.writeString(module.resolve(".git"), "gitdir: ../../.git/modules/inner\n");
        assertEquals(Optional.empty(), RepositoryFacts.read(module));
    }

    @Test
    public void branchesAreFoundFromASubfolder() throws Exception
    {
        Path root = repository("work");
        assertEquals(List.of("main"), read(Files.createDirectories(root.resolve("conf"))).localBranches());
    }

    @Test
    public void theDescriptionHasNoCredentials() throws Exception
    {
        Path root = repository("work", "origin", "https://user:s3cret@code.example.org/group/trade.git");
        assertFalse(read(root).toString().contains("s3cret"));
    }
}
