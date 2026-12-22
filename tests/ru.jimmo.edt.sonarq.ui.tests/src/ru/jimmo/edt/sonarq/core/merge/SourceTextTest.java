/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

/** Tests for {@link SourceText}. */
public class SourceTextTest
{
    @Test
    public void splitsLinesAsTheEditorDoes()
    {
        SourceText text = SourceText.of("a\r\nb\nc\rd\n");

        assertEquals(5, text.size());
        assertEquals("a", text.line(1));
        assertEquals("d", text.line(4));
        assertEquals("", text.line(5));
        assertFalse(text.has(6));
        assertFalse(text.has(0));
    }

    @Test
    public void ignoresByteOrderMarkAndDelimiters()
    {
        assertTrue(SourceText.of("\uFEFFa\r\nb").sameLines(SourceText.of("a\nb")));
        assertFalse(SourceText.of("a \nb").sameLines(SourceText.of("a\nb")));
    }

    @Test
    public void hashesLinesAsTheServerDoes()
    {
        SourceText text = SourceText.of("\ta b\nab\n \t\nc");

        assertEquals("187ef4436122d1cc2f40dc2b92f0eba0", text.hash(1));
        assertEquals("a blank line has no hash", "", text.hash(3));
        assertEquals(List.of(1, 2), text.linesWithHash(text.hash(1)));
    }

    @Test
    public void emptyTextHasOneLine()
    {
        assertEquals(1, SourceText.of("").size());
    }
}
