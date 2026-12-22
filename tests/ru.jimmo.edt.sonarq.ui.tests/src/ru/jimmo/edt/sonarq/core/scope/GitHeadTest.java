/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.eclipse.jgit.lib.RefUpdate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;

/** Tests for {@link GitHead} and {@link DefaultBranch}. */
public class GitHeadTest
{
    private Path folder;

    private TestRepository repository;

    private String commit;

    @Before
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("sonarq-head");
        repository = new TestRepository(folder.resolve("r"));
        repository.write("a", "a");
        commit = repository.commit();
    }

    @After
    public void tearDown()
    {
        repository.close();
        TempDirectories.delete(folder);
    }

    private GitHead head()
    {
        return GitHead.read(repository.root()).orElseThrow();
    }

    @Test
    public void tellsAnotherBranchFromAnotherCommit() throws Exception
    {
        GitHead first = head();
        assertEquals(new GitHead("main", commit), first);
        repository.write("a", "b");
        String second = repository.commit();
        assertTrue(first.isSameCheckout(head()));
        repository.branch("feature/x");
        assertEquals(new GitHead("feature/x", second), head());
        assertFalse(first.isSameCheckout(head()));
    }

    @Test
    public void aDetachedHeadIsKnownByItsCommit() throws Exception
    {
        repository.write("a", "b");
        String second = repository.commit();
        repository.checkout(commit);
        GitHead first = head();
        assertNull(first.branch());
        repository.checkout(second);
        assertFalse(first.isSameCheckout(head()));
    }

    @Test
    public void outsideGitThereIsNothing() throws Exception
    {
        assertEquals(Optional.of(GitHead.NONE), GitHead.read(folder));
        assertEquals(Optional.empty(), DefaultBranch.find(folder));
    }

    @Test
    public void theDefaultBranchOfTheRemoteWins() throws Exception
    {
        assertEquals(Optional.of("main"), DefaultBranch.find(repository.root()));
        repository.remoteBranch("develop", commit);
        RefUpdate head = repository.git().getRepository().updateRef("refs/remotes/origin/HEAD", true);
        head.link("refs/remotes/origin/develop");
        assertEquals(Optional.of("develop"), DefaultBranch.find(repository.root()));
    }
}
