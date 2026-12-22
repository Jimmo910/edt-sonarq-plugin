/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;

import java.util.Map;
import java.util.Set;

import org.junit.Test;

/** Tests for {@link FileChanges}. */
public class FileChangesTest
{
    @Test
    public void aMoveAcrossTheBorderIsADeletionOrAnAddition()
    {
        FileChanges all = new FileChanges(Set.of("src/w.bsl", "w.bsl"), Set.of("src/d.bsl", "d.bsl"),
            Map.of("src/b.bsl", "src/a.bsl", "old/c.bsl", "src/c.bsl", "src/e.bsl", "old/e.bsl", "x.bsl", "y.bsl"),
            true);
        assertEquals(new FileChanges(Set.of("src/w.bsl", "src/e.bsl"), Set.of("src/d.bsl", "src/c.bsl"),
            Map.of("src/b.bsl", "src/a.bsl"), true), all.only(path -> path.startsWith("src/")));
    }

    @Test
    public void aFileThatTookThePlaceOfAMovedOneIsNotDeleted()
    {
        FileChanges all = new FileChanges(Set.of("src/a.bsl"), Set.of(),
            Map.of("old/a.bsl", "src/a.bsl", "old/b.bsl", "src/b.bsl", "src/b.bsl", "src/c.bsl"), true);
        assertEquals(new FileChanges(Set.of("src/a.bsl"), Set.of(), Map.of("src/b.bsl", "src/c.bsl"), true),
            all.only(path -> path.startsWith("src/")));
    }
}
