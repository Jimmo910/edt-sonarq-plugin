/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

import org.junit.Test;

/** The texts of the view exist in both languages, and numbers get the right form of the word. */
public class IssuesMessagesTest
{
    private static final String ISSUES = "замечание|замечания|замечаний";

    @Test
    public void bothBundlesHaveATextForEveryField()
    {
        Set<String> fields = new TreeSet<>();
        for (Field field : IssuesMessages.class.getFields())
        {
            if (field.getType() == String.class && !Modifier.isFinal(field.getModifiers()))
            {
                fields.add(field.getName());
            }
        }
        for (String name : new String[] { "issues.properties", "issues_ru.properties" })
        {
            Properties texts = RussianTexts.load(name);
            assertEquals(name, fields, new TreeSet<>(texts.stringPropertyNames()));
            texts.forEach((key, value) -> assertFalse(name + ' ' + key, value.toString().isBlank()));
        }
    }

    @Test
    public void bothBundlesHaveTheSamePlaceholders()
    {
        Properties english = RussianTexts.load("issues.properties");
        Properties russian = RussianTexts.load("issues_ru.properties");
        for (String key : english.stringPropertyNames())
        {
            for (int i = 0; i < 3; i++)
            {
                String placeholder = "{" + i + "}";
                assertEquals(key, english.getProperty(key).contains(placeholder),
                    russian.getProperty(key).contains(placeholder));
            }
            assertFalse(key + ": an apostrophe is special in a pattern", english.getProperty(key).contains("'"));
        }
    }

    @Test
    public void numbersGetTheRightForm()
    {
        assertEquals("0 замечаний", IssuesMessages.count(0, ISSUES));
        assertEquals("1 замечание", IssuesMessages.count(1, ISSUES));
        assertEquals("2 замечания", IssuesMessages.count(2, ISSUES));
        assertEquals("5 замечаний", IssuesMessages.count(5, ISSUES));
        assertEquals("11 замечаний", IssuesMessages.count(11, ISSUES));
        assertEquals("21 замечание", IssuesMessages.count(21, ISSUES));
        assertEquals("112 замечаний", IssuesMessages.count(112, ISSUES));
        assertEquals("1 issue", IssuesMessages.count(1, "issue|issues"));
        assertEquals("0 issues", IssuesMessages.count(0, "issue|issues"));
    }

    @Test
    public void numbersHaveNoSeparators()
    {
        assertEquals("4560", IssuesMessages.format("{0}", 4560));
    }

    @Test
    public void bigNumbersAreWrittenInGroups()
    {
        try (RussianTexts _ = new RussianTexts())
        {
            assertEquals("0", IssuesMessages.grouped(0));
            assertEquals("999", IssuesMessages.grouped(999));
            assertEquals("72\u00a0203", IssuesMessages.grouped(72_203));
            assertEquals("1\u00a0234\u00a0567", IssuesMessages.grouped(1_234_567));
        }
    }
}
