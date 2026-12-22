/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.TextRange;

/** Tests for {@link TextOffsets}. */
public class TextOffsetsTest
{
    @Test
    public void exactRangeWithTabsCyrillicAndCrLf()
    {
        String text = "Процедура А()\r\n\tЗапрос.Выполнить();\r\nКонецПроцедуры";

        assertEquals("Запрос.Выполнить()", located(text, 2, new TextRange(2, 1, 2, 19)));
    }

    @Test
    public void rangeOverSeveralLinesKeepsTheDelimitersBetween()
    {
        assertEquals("Б;\r\n  В", located("А;\r\n Б;\r\n  В;", 2, new TextRange(2, 1, 3, 3)));
    }

    @Test
    public void lineWithoutARangeIsUnderlinedWithoutIndentation()
    {
        assertEquals("А = 1;", located("\t  А = 1; \t\r\nБ;", 1, null));
    }

    @Test
    public void rangeEndBeyondTheTextIsCut()
    {
        assertEquals("Б;", located("А;\nБ;", 2, new TextRange(2, 0, 9, 4)));
        assertEquals("А;", located("А;\nБ;", 1, new TextRange(1, 0, 1, 100)));
    }

    @Test
    public void rangeThatDoesNotFitTheLineFallsBackToTheLine()
    {
        assertEquals("start behind the line", "А;", located("  А;\nБ;", 1, new TextRange(1, 50, 1, 60)));
        assertEquals("another line", "Б;", located("А;\n Б;", 2, new TextRange(1, 0, 1, 1)));
        assertEquals("empty range", "А;", located("А;\nБ;", 1, new TextRange(1, 1, 1, 1)));
        assertEquals("reversed range", "Б;", located("А;\nБ;", 2, new TextRange(2, 0, 1, 1)));
    }

    @Test
    public void blankLineGetsAnEmptyRangeAndAMissingOneNothing()
    {
        assertEquals("", located("А;\n\t\nБ;", 2, null));
        assertFalse(TextOffsets.of("А;").locate(2, null).isPresent());
        assertFalse(TextOffsets.of("А;").locate(0, null).isPresent());
    }

    @Test
    public void linesAreSplitLikeInTheEditor() throws BadLocationException
    {
        String text = "a\r\nb\n\nc\rd\r\n";
        Document document = new Document(text);
        TextOffsets offsets = TextOffsets.of(text);

        assertEquals(document.getNumberOfLines(), offsets.lines());
        for (int line = 1; line <= offsets.lines(); line++)
        {
            assertEquals(document.getLineOffset(line - 1), offsets.startOf(line));
        }
    }

    @Test
    public void manyLines()
    {
        assertEquals("x", located("x\n".repeat(500), 500, null));
    }

    private static String located(String text, int line, TextRange range)
    {
        TextOffsets.CharRange found = TextOffsets.of(text).locate(line, range).orElseThrow();
        return text.substring(found.start(), found.end());
    }
}
