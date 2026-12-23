/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import ru.jimmo.edt.sonarq.core.localanalysis.DiagnosticsCatalog;

/**
 * Splits the plain text of a rule description into headings, paragraphs and code. The local catalogue keeps no
 * markup but the fences of the listings, so the headings are recognized by their fixed texts. A line of the text is
 * either a whole paragraph or a line of code. Outside of fences code is also recognized by its look, which is all
 * there is in a catalogue saved without them.
 */
final class RuleDescription
{
    /** The first heading: it only says that a description follows. */
    private static final Set<String> DESCRIPTION_HEADINGS =
        Set.of("Описание", "Описание диагностики", "Description"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

    private static final Set<String> HEADINGS =
        Set.of("Примеры", "Источники", "Как исправить", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            "Examples", "Sources", "How to fix"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

    /** A table for those who set the rule up. It comes before the description and is of no use without its lines. */
    private static final Set<String> PARAMETER_HEADINGS =
        Set.of("Параметры", "Parameters"); //$NON-NLS-1$ //$NON-NLS-2$

    /** A whole line in asterisks; inside a line they may belong to an example. */
    private static final Pattern EMPHASIS = Pattern.compile("^(\\*{1,2})([^*]+)\\1(:?)$"); //$NON-NLS-1$

    /** The last heading, followed by technical notes on switching the rule off. */
    private static final Set<String> TAIL_HEADINGS = Set.of("Сниппеты", "Snippets"); //$NON-NLS-1$ //$NON-NLS-2$

    private static final String KEYWORDS = "Процедура|Функция|Если|Иначе|ИначеЕсли|Для|Пока" //$NON-NLS-1$
        + "|Попытка|Исключение|Procedure|Function|If|Else|ElsIf|For|While|Try|Except"; //$NON-NLS-1$

    /** A comment, a directive, a continued string, an assignment or a call, a keyword that opens or closes a block. */
    private static final Pattern CODE_LINE = Pattern.compile("(?iu)\\s*(//.*|[&|#]\\S.*" //$NON-NLS-1$
        + "|[\\p{L}_][^:]*[=()].*;(\\s*//.*)?|[\\p{L}_]+;(\\s*//.*)?" //$NON-NLS-1$
        + "|(Возврат|Return)\\s.*;|(Попытка|Иначе|Исключение|Try|Else|Except)" //$NON-NLS-1$
        + "|(Конец(Процедуры|Функции|Если|Цикла|Попытки)|End(Procedure|Function|If|Do|Try));?(\\s*//.*)?" //$NON-NLS-1$
        + "|(" + KEYWORDS + ")\\s.*(Тогда|Then|Цикл|Do|\\)|Экспорт|Export))\\s*"); //$NON-NLS-1$ //$NON-NLS-2$

    private RuleDescription()
    {
    }

    /**
     * @param text the plain text, not {@code null}
     * @param name the name of the rule, which the text may start with, not {@code null}
     * @return the pieces, never {@code null}
     */
    static List<TextBlock> parse(String text, String name)
    {
        List<TextBlock> blocks = new ArrayList<>();
        List<String> code = new ArrayList<>();
        boolean parameters = false;
        boolean fenced = false;
        for (String line : text.lines().toList())
        {
            if (line.equals(DiagnosticsCatalog.CODE_FENCE))
            {
                flush(code, blocks);
                fenced = !fenced;
                continue;
            }
            if (fenced)
            {
                if (!parameters)
                {
                    code.add(line.stripTrailing());
                }
                continue;
            }
            String trimmed = line.strip();
            if (TAIL_HEADINGS.contains(trimmed))
            {
                break;
            }
            if (PARAMETER_HEADINGS.contains(trimmed))
            {
                parameters = true;
            }
            else if (HEADINGS.contains(trimmed) || DESCRIPTION_HEADINGS.contains(trimmed))
            {
                parameters = false;
            }
            if (parameters)
            {
                continue;
            }
            if (isCode(line, !code.isEmpty()))
            {
                code.add(line.stripTrailing());
                continue;
            }
            flush(code, blocks);
            if (HEADINGS.contains(trimmed))
            {
                blocks.add(new TextBlock(TextBlock.Kind.HEADING, trimmed));
            }
            else if (!trimmed.isEmpty() && !DESCRIPTION_HEADINGS.contains(trimmed)
                && !(blocks.isEmpty() && isTitle(trimmed, name)))
            {
                blocks.add(new TextBlock(TextBlock.Kind.PARAGRAPH, EMPHASIS.matcher(trimmed).replaceFirst("$2$3")));
            }
        }
        flush(code, blocks);
        return blocks;
    }

    /** Inside a listing, empty and indented lines belong to it as well. */
    private static boolean isCode(String line, boolean insideCode)
    {
        return CODE_LINE.matcher(line).matches()
            || insideCode && (line.isBlank() || Character.isWhitespace(line.charAt(0)));
    }

    private static void flush(List<String> code, List<TextBlock> blocks)
    {
        String listing = String.join("\n", code).stripTrailing(); //$NON-NLS-1$
        if (!listing.isEmpty())
        {
            blocks.add(new TextBlock(TextBlock.Kind.CODE, listing));
        }
        code.clear();
    }

    private static boolean isTitle(String line, String name)
    {
        return !name.isEmpty() && line.startsWith(name)
            && line.substring(name.length()).matches("\\s*(\\(\\w+\\))?"); //$NON-NLS-1$
    }
}
