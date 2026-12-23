/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import static org.junit.Assert.assertEquals;

import java.util.List;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.localanalysis.MarkdownHtml;
import ru.jimmo.edt.sonarq.ui.issues.TextBlock.Kind;
import ru.jimmo.edt.sonarq.ui.views.RuleHtml;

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
    public void aFencedListingKeepsEveryLineOnTheWayFromTheMarkdownOfTheRule()
    {
        String markdown = String.join("\n", //$NON-NLS-1$
            "## Примеры", "", "Неправильно:", "```bsl", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            "Процедура Проверить(Отказ)", "", //$NON-NLS-1$ //$NON-NLS-2$
            "    // ...", "    ", //$NON-NLS-1$ //$NON-NLS-2$
            "КонецПроцедуры", "```", "Правильно:", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            "```sdbl", "ВЫБРАТЬ", "    Т.Имя", "ИЗ", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            "    Таблица КАК Т", "```"); //$NON-NLS-1$ //$NON-NLS-2$
        String wrong = "Процедура Проверить(Отказ)\n\n    // ...\n\nКонецПроцедуры"; //$NON-NLS-1$
        String right = "ВЫБРАТЬ\n    Т.Имя\nИЗ\n    Таблица КАК Т"; //$NON-NLS-1$
        assertEquals(
            List.of(new TextBlock(Kind.HEADING, "Примеры"), //$NON-NLS-1$
                new TextBlock(Kind.PARAGRAPH, "Неправильно:"), new TextBlock(Kind.CODE, wrong), //$NON-NLS-1$
                new TextBlock(Kind.PARAGRAPH, "Правильно:"), new TextBlock(Kind.CODE, right)), //$NON-NLS-1$
            RuleDescription.parse(RuleHtml.toPlainText(MarkdownHtml.toHtml(markdown)), "")); //$NON-NLS-1$
    }

    @Test
    public void theEndOfABlockStaysInAListingSavedWithoutFences()
    {
        String code = "Процедура Проверить()\n    // ...\n\nКонецПроцедуры\nEndProcedure // Проверить"; //$NON-NLS-1$
        assertEquals(List.of(new TextBlock(Kind.CODE, code)), RuleDescription.parse(code, "")); //$NON-NLS-1$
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
