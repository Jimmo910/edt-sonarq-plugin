/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.suppress;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** Tests for {@link BslCommentScanner}. */
public class BslCommentScannerTest
{
    private static final int NONE = BslCommentScanner.NONE;

    private static List<Integer> scan(String... lines)
    {
        BslCommentScanner scanner = new BslCommentScanner();
        List<Integer> starts = new ArrayList<>();
        for (String line : lines)
        {
            starts.add(scanner.next(line));
        }
        return starts;
    }

    @Test
    public void findsCommentsOfTheirOwnAndAfterCode()
    {
        assertEquals(List.of(0, 2, 7, NONE, NONE, NONE),
            scan("// a", "\t // b", "a = 1; // c // d", "a = 1 / 2;", "", "   "));
    }

    @Test
    public void slashesInAStringLiteralAreNoComment()
    {
        assertEquals(List.of(NONE), scan("a = \"http://b\";"));
        assertEquals(List.of(16), scan("a = \"http://b\"; // c"));
        assertEquals("a doubled quote does not end it", List.of(NONE), scan("a = \"b \"\"// c\"\" d\";"));
        assertEquals("an empty one", List.of(8), scan("a = \"\"; // b"));
        assertEquals("a quote only", List.of(10), scan("a = \"\"\"\"; // b"));
    }

    @Test
    public void aStringLiteralGoesOnAfterABar()
    {
        assertEquals(List.of(NONE, NONE, 0, NONE, 7),
            scan("a = \"b // c", "\t|d // e \"\" // f", "// g", "", "| h\";  // i"));
    }

    @Test
    public void anUnclosedStringLiteralEndsWithoutABar()
    {
        assertEquals(List.of(NONE, 7), scan("a = \"b", "a = 1; // c"));
    }

    @Test
    public void aQuoteInACommentBeginsNothing()
    {
        assertEquals(List.of(0, 7), scan("// \"a", "b = 1; // c"));
    }

    @Test
    public void aDateLiteralIsNoComment()
    {
        assertEquals(List.of(20), scan("a = '2026//12//22'; // b"));
        assertEquals("an unclosed one is only a sign", List.of(6), scan("a = ' // b"));
    }
}
