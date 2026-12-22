/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.SourceText;

/** Tests for {@link SuppressedLines}. */
public class SuppressedLinesTest
{
    private static final String RULE = "bsl-language-server:MagicNumber";

    private static SuppressedLines of(String... lines)
    {
        return SuppressedLines.of(SourceText.of(String.join("\n", lines)));
    }

    @Test
    public void aPairOfCommentsSuppressesTheLinesBetween()
    {
        SuppressedLines lines = of("a", "\t// BSLLS:MagicNumber-off", "b", "// BSLLS:MagicNumber-on", "c");
        assertFalse(lines.contains(RULE, 1));
        assertTrue(lines.contains(RULE, 3));
        assertTrue("without the repository", lines.contains("MagicNumber", 3));
        assertFalse(lines.contains("bsl-language-server:LineLength", 3));
        assertFalse("a rule of another tool", lines.contains("other:MagicNumber", 3));
        assertFalse(lines.contains(RULE, 5));
        assertFalse("an issue of the whole file", lines.contains(RULE, 0));
    }

    @Test
    public void withoutAnEndTheRestOfTheModuleIsSuppressed()
    {
        SuppressedLines lines = of("a", "//BSLLS:MagicNumber-выкл", "b", "// BSLLS:LineLength-on", "c");
        assertFalse(lines.contains(RULE, 1));
        assertTrue(lines.contains(RULE, 5));
    }

    @Test
    public void aCommentWithoutARuleIsAboutAllRules()
    {
        SuppressedLines lines = of("// BSLLS-off", "a", "// BSLLS:MagicNumber-on", "b", "// BSLLS-on", "c");
        assertTrue(lines.contains(RULE, 2));
        assertTrue("one rule does not end what was said about all", lines.contains(RULE, 4));
        assertFalse(lines.contains(RULE, 6));
    }

    @Test
    public void aCommentAfterCodeIsAboutItsLine()
    {
        SuppressedLines lines = of("a = 1; // BSLLS:MagicNumber-off", "b = 2;");
        assertTrue(lines.contains(RULE, 1));
        assertFalse(lines.contains(RULE, 2));
    }

    @Test
    public void otherCommentsMeanNothing()
    {
        assertTrue(of("// off", "a // MagicNumber-off", "\"http://example.org\"").isEmpty());
        assertTrue(SuppressedLines.mayContainComment("// bslls:MagicNumber-off"));
        assertFalse(SuppressedLines.mayContainComment("a = 1;"));
    }

    @Test
    public void aStringLiteralSuppressesNothing()
    {
        assertTrue(of("Message(\"// BSLLS-off\");", "a = 1;").isEmpty());
        assertTrue(of("a = \"\"\"// BSLLS-off\"\"\";").isEmpty());
        assertTrue(of("a = \"one", "|// BSLLS-off", "|two\";").isEmpty());

        SuppressedLines lines = of("a = \"// BSLLS-off\"; // BSLLS:MagicNumber-off", "b = 2;");
        assertTrue("the comment after it does", lines.contains(RULE, 1));
        assertFalse(lines.contains("LineLength", 1));
        assertFalse(lines.contains(RULE, 2));
    }

    @Test
    public void aCommentBetweenTheLinesOfAStringLiteralCounts()
    {
        SuppressedLines lines = of("a = \"one", "// BSLLS:MagicNumber-off", "|two\";", "// BSLLS:MagicNumber-on");
        assertTrue(lines.contains(RULE, 3));
    }
}
