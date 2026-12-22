/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.suppress.BslCommentScanner;
import ru.jimmo.edt.sonarq.core.suppress.BslSuppression;

/**
 * The lines of a module for which comments switch rules of BSL Language Server off.
 *
 * <p>Follows the engine: a comment of its own line works until the opposite comment or the end of the module, one
 * after code only for that line; without a rule it is about all rules.
 */
final class SuppressedLines
{
    private static final String MARK = "BSLLS"; //$NON-NLS-1$

    private static final Pattern COMMENT = Pattern.compile("//\\s*BSLLS(?::(\\w+))?-(off|on|выкл|вкл)", //$NON-NLS-1$
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final List<String> OFF = List.of("off", "выкл"); //$NON-NLS-1$ //$NON-NLS-2$

    /** Stands for all rules. */
    private static final String ALL = ""; //$NON-NLS-1$

    private final List<Region> regions = new ArrayList<>();

    private SuppressedLines()
    {
    }

    /**
     * @param text the text of the module, not {@code null}
     * @return its suppressed lines, never {@code null}
     */
    static SuppressedLines of(SourceText text)
    {
        SuppressedLines result = new SuppressedLines();
        Map<String, Integer> open = new HashMap<>();
        BslCommentScanner comments = new BslCommentScanner();
        for (int line = 1; line <= text.size(); line++)
        {
            String content = text.line(line);
            int start = comments.next(content);
            Matcher comment = start != BslCommentScanner.NONE ? COMMENT.matcher(content) : null;
            if (comment == null || !comment.find(start))
            {
                continue;
            }
            String rule = comment.group(1) != null ? lower(comment.group(1)) : ALL;
            boolean off = OFF.contains(lower(comment.group(2)));
            if (!content.substring(0, start).isBlank())
            {
                if (off)
                {
                    result.regions.add(new Region(rule, line, line));
                }
            }
            else if (off)
            {
                open.putIfAbsent(rule, line);
            }
            else if (open.containsKey(rule))
            {
                result.regions.add(new Region(rule, open.remove(rule), line));
            }
        }
        open.forEach((rule, line) -> result.regions.add(new Region(rule, line, Integer.MAX_VALUE)));
        return result;
    }

    /**
     * @param text a piece of text, not {@code null}
     * @return whether it may contain a comment that switches rules off or on
     */
    static boolean mayContainComment(String text)
    {
        return text.toUpperCase(Locale.ROOT).contains(MARK);
    }

    boolean isEmpty()
    {
        return regions.isEmpty();
    }

    /**
     * @param ruleKey the rule key, with or without its repository, not {@code null}
     * @param line the 1-based line, {@code 0} for an issue of the whole file
     * @return whether the rule is off there; always {@code false} for rules of other tools
     */
    boolean contains(String ruleKey, int line)
    {
        String rule = BslSuppression.bareRuleKey(ruleKey);
        if (rule.indexOf(':') >= 0)
        {
            return false;
        }
        String name = lower(rule);
        return regions.stream().anyMatch(region -> region.first() <= line && line <= region.last()
            && (region.rule().equals(ALL) || region.rule().equals(name)));
    }

    private static String lower(String text)
    {
        return text.toLowerCase(Locale.ROOT);
    }

    /**
     * Lines with a rule switched off.
     *
     * @param rule the rule in lower case, {@link #ALL} for all of them
     * @param first the first line
     * @param last the last line
     */
    private record Region(String rule, int first, int last)
    {
    }
}
