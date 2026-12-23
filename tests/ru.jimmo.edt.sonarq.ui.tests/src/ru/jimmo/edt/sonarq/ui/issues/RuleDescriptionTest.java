/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import static org.junit.Assert.assertEquals;

import java.util.List;

import org.junit.Test;

import ru.jimmo.edt.sonarq.ui.issues.TextBlock.Kind;

/** The plain text of the catalogue is split into headings, paragraphs and code. */
public class RuleDescriptionTest
{
    @Test
    public void theTitleAndTheFirstHeadingAreLeftOut()
    {
        assertEquals(List.of(new TextBlock(Kind.PARAGRAPH, "Каждый проход цикла обращается к базе.")),
            RuleDescription.parse("Запрос в цикле (QueryInCycle)\nОписание диагностики\n"
                + "Каждый проход цикла обращается к базе.", "Запрос в цикле"));
    }

    @Test
    public void aListingKeepsItsLinesTogether()
    {
        String code = "Если Готово Тогда\n    Сообщить(\"Да\");\n\n    Возврат;\nКонецЕсли;";
        assertEquals(
            List.of(new TextBlock(Kind.HEADING, "Примеры"), new TextBlock(Kind.PARAGRAPH, "Неправильно:"),
                new TextBlock(Kind.CODE, code), new TextBlock(Kind.PARAGRAPH, "Правильно:"),
                new TextBlock(Kind.CODE, "Возврат Готово;")),
            RuleDescription.parse("Примеры\n\nНеправильно:\n" + code + "\n\nПравильно:\nВозврат Готово;", ""));
    }

    @Test
    public void listItemsAreNotCode()
    {
        assertEquals(List.of(new TextBlock(Kind.PARAGRAPH, "- методы (процедуры и функции);")),
            RuleDescription.parse("- методы (процедуры и функции);", ""));
    }

    @Test
    public void theTableOfTheParametersIsLeftOut()
    {
        assertEquals(
            List.of(new TextBlock(Kind.PARAGRAPH, "Не прячьте исключения."), new TextBlock(Kind.HEADING, "Примеры"),
                new TextBlock(Kind.PARAGRAPH, "Неправильно")),
            RuleDescription.parse("Пустое исключение (EmptyCatch)\nПараметры\nИмя Тип Описание\nmode Булево false\n"
                + "Описание диагностики\nНе прячьте исключения.\nПримеры\n*Неправильно*", "Пустое исключение"));
    }

    @Test
    public void asterisksInsideALineStay()
    {
        String line = "Шаблон \\s*;\\s*\\S+ и hashFiles('**/*.bsl')";
        assertEquals(List.of(new TextBlock(Kind.PARAGRAPH, line), new TextBlock(Kind.PARAGRAPH, "Правильно:")),
            RuleDescription.parse(line + "\n**Правильно**:", ""));
    }

    @Test
    public void technicalNotesAtTheEndAreLeftOut()
    {
        assertEquals(List.of(new TextBlock(Kind.PARAGRAPH, "Text.")),
            RuleDescription.parse("Description\nText.\nSnippets\n// BSLLS:Rule-off", ""));
        assertEquals(List.of(), RuleDescription.parse("", "Rule"));
    }
}
