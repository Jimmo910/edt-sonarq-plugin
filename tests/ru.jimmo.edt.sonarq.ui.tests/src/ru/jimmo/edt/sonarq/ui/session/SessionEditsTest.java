/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Map;
import java.util.Set;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.scope.LocalChange;
import ru.jimmo.edt.sonarq.core.scope.LocalChange.Kind;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges.Problem;

/** Tests for {@link SessionEdits}. */
public class SessionEditsTest
{
    private static final LocalChanges NO_GIT = new LocalChanges(Problem.NO_REPOSITORY, null, Map.of());

    private static final LocalChanges NOTHING = new LocalChanges(null, "abc", Map.of());

    private final SessionEdits edits = new SessionEdits();

    private static FileChanges move(String from, String to)
    {
        return new FileChanges(Set.of(), Set.of(), Map.of(to, from), true);
    }

    @Test
    public void aCheckoutLeavesOnlyWhatWasSavedInAnEditor()
    {
        edits.gitTold(NO_GIT, Set.of());
        edits.changedOnDisk(FileChanges.written("a.bsl", "b.bsl"));
        edits.saved("a.bsl");
        edits.checkoutChanged();
        edits.changedOnDisk(FileChanges.written("c.bsl"));
        edits.gitTold(NO_GIT, Set.of());
        assertEquals(Set.of("a.bsl"), edits.all().keySet());
    }

    @Test
    public void whatWasSavedInAnEditorIsToldFromOtherFiles()
    {
        edits.gitTold(NO_GIT, Set.of());
        edits.saved("a.bsl");
        edits.changedOnDisk(FileChanges.written("a.bsl", "b.bsl"));
        assertTrue(edits.isSavedInEditor("a.bsl"));
        assertFalse(edits.isSavedInEditor("b.bsl"));
        assertFalse(edits.isSavedInEditor("c.bsl"));
        edits.changedOnDisk(move("a.bsl", "d.bsl"));
        assertTrue("it is still the user's", edits.isSavedInEditor("d.bsl"));
    }

    @Test
    public void filesWrittenBeforeTheFirstAnswerCountOnlyWithoutGit()
    {
        edits.changedOnDisk(FileChanges.written("a.bsl"));
        edits.gitTold(NOTHING, Set.of());
        edits.gitTold(NO_GIT, Set.of());
        assertEquals(Map.of(), edits.all());
        edits.askAgain();
        edits.changedOnDisk(FileChanges.written("b.bsl"));
        edits.gitTold(NO_GIT, Set.of());
        assertEquals(Set.of("b.bsl"), edits.all().keySet());
    }

    @Test
    public void aMovedModuleIsFollowedToTheEnd()
    {
        edits.saved("a.bsl");
        edits.changedOnDisk(move("a.bsl", "b.bsl"));
        edits.changedOnDisk(move("b.bsl", "c.bsl"));
        assertEquals(Map.of("c.bsl", new LocalChange("c.bsl", Kind.RENAMED, "a.bsl")), edits.all());
        edits.changedOnDisk(FileChanges.deleted("c.bsl"));
        assertEquals(Map.of("a.bsl", new LocalChange("a.bsl", Kind.DELETED, "a.bsl")), edits.all());
        edits.changedOnDisk(FileChanges.written("a.bsl"));
        assertEquals(Kind.MODIFIED, edits.all().get("a.bsl").kind());
    }

    @Test
    public void aRenameOnlyGitNoticedIsFollowedToo()
    {
        edits.saved("a.bsl");
        edits.changedOnDisk(new FileChanges(Set.of("b.bsl"), Set.of("a.bsl"), Map.of(), true));
        LocalChange renamed = new LocalChange("b.bsl", Kind.RENAMED, "a.bsl");
        edits.gitTold(new LocalChanges(null, "abc", Map.of("b.bsl", renamed)), Set.of());
        assertEquals(Map.of("b.bsl", renamed), edits.all());
    }
}
