/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;

/** Tests for {@link GitInputs}. */
public class GitInputsTest
{
    private Path folder;

    private TestRepository repository;

    private String first;

    @Before
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("sonarq-inputs").toRealPath();
        repository = new TestRepository(folder.resolve("repository"));
        repository.write("a.bsl", "a\n");
        first = repository.commit();
    }

    @After
    public void tearDown()
    {
        repository.close();
        TempDirectories.delete(folder);
    }

    private GitInputs read()
    {
        return GitInputs.read(repository.root(), "main");
    }

    @Test
    public void changedFilesAreNoOtherState() throws Exception
    {
        GitInputs inputs = read();
        assertEquals("main", inputs.head().orElseThrow().branch());
        assertTrue(inputs.isUnchanged());
        repository.write("a.bsl", "changed\n");
        repository.write("b.bsl", "b\n");
        assertTrue(inputs.isUnchanged());
    }

    @Test
    public void onlyTheContentOfTheIndexCounts() throws Exception
    {
        repository.write("b.bsl", "b\n");
        GitInputs inputs = read();
        Path index = repository.root().resolve(".git/index");
        Files.setLastModifiedTime(index,
            FileTime.fromMillis(Files.getLastModifiedTime(index).toMillis() + 10_000));
        assertTrue("written anew", inputs.isUnchanged());
        repository.stageAll();
        assertFalse(inputs.isUnchanged());
    }

    @Test
    public void anotherHeadIsAnotherState() throws Exception
    {
        GitInputs inputs = read();
        repository.branch("feature");
        assertFalse("another branch at the same commit", inputs.isUnchanged());
    }

    @Test
    public void anotherCommitOfTheBaseBranchIsAnotherState() throws Exception
    {
        repository.write("a.bsl", "changed\n");
        repository.commit();
        GitInputs inputs = read();
        repository.remoteBranch("main", first);
        assertFalse(inputs.isUnchanged());
    }

    @Test
    public void outsideGitNothingChanges()
    {
        GitInputs inputs = GitInputs.read(folder, "main");
        assertEquals(GitHead.NONE, inputs.head().orElseThrow());
        assertTrue(inputs.isUnchanged());
    }
}
