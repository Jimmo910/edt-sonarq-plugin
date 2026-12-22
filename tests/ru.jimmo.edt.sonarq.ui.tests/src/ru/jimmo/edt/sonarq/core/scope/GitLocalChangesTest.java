/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.eclipse.jgit.api.MergeResult;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.scope.LocalChange.Kind;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges.Problem;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;

/** Tests for {@link GitLocalChanges} and {@link ChangedLineSet}. */
public class GitLocalChangesTest
{
    private static final String LONG_TEXT = "a\nb\nc\nd\ne\nf\ng\nh\n";

    private Path temp;

    private TestRepository repository;

    private String base;

    @Before
    public void setUp() throws Exception
    {
        temp = Files.createTempDirectory("sonarq-changes-test").toRealPath();
        repository = new TestRepository(temp.resolve("work"));
        repository.write("conf/a.bsl", "1\n2\n3\n");
        repository.write("conf/b.bsl", LONG_TEXT);
        repository.write("conf/c.bsl", "c\n");
        repository.write("other/o.bsl", "o\n");
        base = repository.commit();
        repository.branch("feature");
    }

    @After
    public void tearDown()
    {
        repository.close();
        TempDirectories.delete(temp);
    }

    private LocalChanges find(String folder, String branch, String... unsaved)
    {
        return GitLocalChanges.find(repository.root().resolve(folder), branch, Set.of(unsaved));
    }

    private LocalChanges find()
    {
        return find("conf", "main");
    }

    private static Map<String, Kind> kinds(LocalChanges changes)
    {
        assertEquals(null, changes.problem());
        Map<String, Kind> kinds = new TreeMap<>();
        changes.files().values().forEach(change -> kinds.put(change.path(), change.kind()));
        return kinds;
    }

    @Test
    public void nothingChanged()
    {
        LocalChanges changes = find();
        assertEquals(Map.of(), kinds(changes));
        assertEquals(base, changes.mergeBase());
        assertEquals(ChangeScope.of(Set.of()), changes.toChangeScope());
    }

    @Test
    public void committedStagedUnstagedAndUntrackedFilesAreFound() throws Exception
    {
        repository.write("conf/a.bsl", "1\ncommitted\n3\n");
        repository.commit();
        repository.write("conf/b.bsl", LONG_TEXT + "staged\n");
        repository.write("conf/new/staged.bsl", "s\n");
        repository.stageAll();
        repository.write("conf/c.bsl", "unstaged\n");
        repository.write("conf/new/untracked.bsl", "u\n");
        repository.write("other/o.bsl", "outside the project\n");
        assertEquals(Map.of("a.bsl", Kind.MODIFIED, "b.bsl", Kind.MODIFIED, "c.bsl", Kind.MODIFIED,
            "new/staged.bsl", Kind.ADDED, "new/untracked.bsl", Kind.ADDED), kinds(find()));
        assertEquals("the whole repository", 6, find("", "main").files().size());
        assertTrue(find("", "main").files().containsKey("other/o.bsl"));
    }

    @Test
    public void changesOfOthersOnTheBaseBranchAreNotMine() throws Exception
    {
        repository.write("conf/a.bsl", "mine\n");
        repository.commit();
        repository.checkout("main");
        repository.write("conf/c.bsl", "theirs\n");
        repository.commit();
        repository.checkout("feature");
        LocalChanges changes = find();
        assertEquals(Map.of("a.bsl", Kind.MODIFIED), kinds(changes));
        assertEquals(base, changes.mergeBase());
    }

    @Test
    public void undoneChangesAreNoChanges() throws Exception
    {
        repository.write("conf/a.bsl", "staged\n");
        repository.write("conf/new.bsl", "staged\n");
        repository.stageAll();
        repository.write("conf/a.bsl", "1\n2\n3\n");
        Files.delete(repository.root().resolve("conf/new.bsl"));
        assertEquals(Map.of(), kinds(find()));
    }

    @Test
    public void ignoredFilesAreLeftOut() throws Exception
    {
        repository.write(".gitignore", "bin/\n*.log\n");
        repository.commit();
        repository.write("conf/bin/x.bsl", "x\n");
        repository.write("conf/x.log", "x\n");
        assertEquals(Map.of(), kinds(find()));
    }

    @Test
    public void deletedFilesAreFound() throws Exception
    {
        Files.delete(repository.root().resolve("conf/a.bsl"));
        assertEquals(Map.of("a.bsl", new LocalChange("a.bsl", Kind.DELETED, "a.bsl")), find().files());
        repository.stageAll();
        assertEquals(Map.of("a.bsl", Kind.DELETED), kinds(find()));
    }

    @Test
    public void aRenamedFileKeepsItsOldPath() throws Exception
    {
        Files.delete(repository.root().resolve("conf/b.bsl"));
        repository.write("conf/moved/b2.bsl", LONG_TEXT + "i\n");
        LocalChanges untracked = find();
        assertEquals(Map.of("moved/b2.bsl", new LocalChange("moved/b2.bsl", Kind.RENAMED, "b.bsl")),
            untracked.files());
        assertEquals(ChangeScope.of(Set.of("moved/b2.bsl", "b.bsl")), untracked.toChangeScope());
        repository.commit();
        assertEquals(untracked.files(), find().files());
    }

    @Test
    public void filesLeftOutOfASparseCheckoutAreNotDeleted() throws Exception
    {
        repository.write("conf/a.bsl", "of the feature\n");
        repository.commit();
        repository.leaveOut(Set.of("conf/a.bsl", "conf/b.bsl"));
        Files.delete(repository.root().resolve("conf/c.bsl"));
        assertEquals("only the content in the index counts", Map.of("a.bsl", Kind.MODIFIED, "c.bsl", Kind.DELETED),
            kinds(find()));
    }

    @Test
    public void filesInConflictAreMine() throws Exception
    {
        repository.write("conf/a.bsl", "mine\n");
        repository.write("conf/c.bsl", "mine\n");
        repository.write("conf/new.bsl", "mine\n");
        repository.commit();
        repository.checkout("main");
        repository.write("conf/a.bsl", "theirs\n");
        repository.write("conf/c.bsl", "theirs\n");
        repository.write("conf/new.bsl", "theirs\n");
        repository.commit();
        repository.checkout("feature");
        MergeResult merge = repository.git().merge().include(repository.git().getRepository().resolve("main")).call();
        assertEquals(MergeResult.MergeStatus.CONFLICTING, merge.getMergeStatus());
        Files.delete(repository.root().resolve("conf/c.bsl"));

        LocalChanges changes = find();

        assertEquals(Map.of("a.bsl", Kind.MODIFIED, "c.bsl", Kind.DELETED, "new.bsl", Kind.ADDED), kinds(changes));
        assertEquals("the merge base has no such file", null, changes.files().get("new.bsl").oldPath());
    }

    @Test
    public void unsavedFilesAreMine()
    {
        assertEquals(Map.of("c.bsl", Kind.MODIFIED), kinds(find("conf", "main", "c.bsl")));
    }

    @Test
    public void theRemoteBranchIsPreferred() throws Exception
    {
        repository.write("conf/a.bsl", "x\n");
        String pushed = repository.commit();
        assertEquals(1, find().files().size());
        repository.remoteBranch("main", pushed);
        LocalChanges changes = find();
        assertEquals(pushed, changes.mergeBase());
        assertEquals(Map.of(), changes.files());
    }

    @Test
    public void aDetachedHeadIsCompared() throws Exception
    {
        repository.write("conf/a.bsl", "x\n");
        repository.checkout(repository.commit());
        assertEquals(Map.of("a.bsl", Kind.MODIFIED), kinds(find()));
    }

    @Test
    public void filesThatMatchTheIndexAreNotRead() throws Exception
    {
        Path file = repository.root().resolve("conf/a.bsl");
        FileTime past = FileTime.fromMillis(1_700_000_000_000L);
        Files.setLastModifiedTime(file, past);
        repository.stageAll();
        Files.writeString(file, "4\n5\n6\n");
        Files.setLastModifiedTime(file, past);
        assertEquals("same size and time as in the index", Map.of(), kinds(find()));
    }

    @Test
    public void unknownIsNotNothing() throws Exception
    {
        assertEquals(Problem.NO_BASE_BRANCH, find("conf", "missing").problem());
        assertEquals(Problem.NO_BASE_BRANCH, find("conf", "").problem());
        assertEquals(Problem.NO_REPOSITORY, GitLocalChanges.find(temp, "main", Set.of()).problem());
        assertFalse(find("conf", "missing").isKnown());
        assertEquals(ChangeScope.unknown(), find("conf", "missing").toChangeScope());
        try (TestRepository empty = new TestRepository(temp.resolve("empty")))
        {
            assertEquals(Problem.NO_COMMITS, GitLocalChanges.find(empty.root(), "main", Set.of()).problem());
        }
    }

    @Test
    public void aShallowCloneWithoutTheMergeBaseIsUnknown() throws Exception
    {
        repository.write("conf/a.bsl", "x\n");
        String mine = repository.commit();
        repository.checkout("main");
        repository.write("conf/a.bsl", "y\n");
        String theirs = repository.commit();
        repository.checkout("feature");
        Files.writeString(repository.root().resolve(".git/shallow"), mine + "\n" + theirs + "\n");
        assertEquals(Problem.SHALLOW_CLONE, find().problem());
    }

    @Test
    public void unrelatedBranchesHaveNoMergeBase() throws Exception
    {
        repository.git().checkout().setOrphan(true).setName("orphan").call();
        // The same content could give the same commit as the first one.
        repository.write("conf/a.bsl", "x\n");
        repository.commit();
        assertEquals(Problem.NO_MERGE_BASE, find().problem());
    }

    @Test
    public void aLinkedWorktreeHasItsOwnHeadAndIndex() throws Exception
    {
        repository.write("conf/a.bsl", "of the feature\n");
        repository.commit();
        repository.checkout("main");
        // JGit cannot add a worktree, so its files are written the way git does it.
        Path worktree = Files.createDirectories(temp.resolve("linked"));
        Path main = repository.root().resolve(".git");
        Path gitDir = Files.createDirectories(main.resolve("worktrees/linked"));
        Files.writeString(gitDir.resolve("HEAD"), "ref: refs/heads/feature\n");
        Files.writeString(gitDir.resolve("commondir"), "../..\n");
        Files.writeString(gitDir.resolve("gitdir"), worktree.resolve(".git") + "\n");
        Files.writeString(worktree.resolve(".git"), "gitdir: " + gitDir + "\n");
        Files.copy(main.resolve("index"), gitDir.resolve("index"));
        for (String path : List.of("conf/a.bsl", "conf/b.bsl", "conf/c.bsl", "other/o.bsl"))
        {
            Files.createDirectories(worktree.resolve(path).getParent());
            Files.copy(repository.root().resolve(path), worktree.resolve(path));
        }
        Files.writeString(worktree.resolve("conf/a.bsl"), "of the feature\n");
        Files.writeString(worktree.resolve("conf/new.bsl"), "n\n");

        LocalChanges linked = GitLocalChanges.find(worktree.resolve("conf"), "main", Set.of());

        assertEquals(Map.of("a.bsl", Kind.MODIFIED, "new.bsl", Kind.ADDED), kinds(linked));
        assertEquals("the main working tree is on main", Map.of(), kinds(find()));
    }

    @Test
    public void aSubmoduleIsComparedInItsOwnRepository() throws Exception
    {
        try (TestRepository inner = new TestRepository(temp.resolve("inner")))
        {
            inner.write("src/m.bsl", "m\n");
            inner.commit();
        }
        Path module = Files.createDirectories(repository.root().resolve("conf/lib"));
        Files.createDirectories(repository.root().resolve(".git/modules"));
        Files.move(temp.resolve("inner/.git"), repository.root().resolve(".git/modules/lib"),
            StandardCopyOption.ATOMIC_MOVE);
        Files.writeString(module.resolve(".git"), "gitdir: ../../.git/modules/lib\n");
        Files.createDirectories(module.resolve("src"));
        Files.writeString(module.resolve("src/m.bsl"), "changed\n");

        assertEquals(Map.of("m.bsl", Kind.MODIFIED),
            kinds(GitLocalChanges.find(module.resolve("src"), "main", Set.of())));
        assertEquals("the outer project does not own its files", Map.of(), kinds(find()));
    }

    private Optional<Set<Integer>> lines(LocalChanges changes, String path, String text)
    {
        return ChangedLineSet.of(repository.root().resolve("conf"), changes, path, SourceText.of(text));
    }

    @Test
    public void changedLinesAreCountedInTheCurrentText() throws Exception
    {
        LocalChanges changes = find();
        assertEquals(Optional.of(Set.of()), lines(changes, "a.bsl", "\uFEFF1\r\n2\r\n3\r\n"));
        assertEquals(Optional.of(Set.of(1, 3)), lines(changes, "a.bsl", "0\n1\nnew\n3\n"));
        assertEquals("a deletion changes no line that is left", Optional.of(Set.of()),
            lines(changes, "a.bsl", "1\n3\n"));
    }

    @Test
    public void allLinesOfANewFileAreChanged() throws Exception
    {
        repository.write("conf/new.bsl", "1\n2");
        assertEquals(Optional.of(Set.of(1, 2)), lines(find(), "new.bsl", "1\n2"));
    }

    @Test
    public void aRenamedFileIsComparedWithTheOldOne() throws Exception
    {
        Files.delete(repository.root().resolve("conf/b.bsl"));
        repository.write("conf/b2.bsl", LONG_TEXT);
        assertEquals(Optional.of(Set.of(1)), lines(find(), "b2.bsl", "new\n" + LONG_TEXT));
    }

    @Test
    public void linesAreUnknownWhenTheChangesAre() throws IOException
    {
        assertEquals(Optional.empty(), lines(find("conf", "missing"), "a.bsl", "1\n"));
    }
}
