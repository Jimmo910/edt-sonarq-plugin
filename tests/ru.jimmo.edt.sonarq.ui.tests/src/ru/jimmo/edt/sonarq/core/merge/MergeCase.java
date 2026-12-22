/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;

/**
 * Builds the inputs of one file merge and writes its result as one line, so that a test reads as a table row.
 *
 * <p>The notation of {@link #describe}: {@code k1@5} is the server issue k1 on line 5, {@code @?} an unknown
 * place, {@code @5*} a reported line, {@code +Rule@5} a new live issue, {@code ?Rule@5} an unverified one,
 * {@code #m1} the key in the merge request, {@code ~} a stale result, {@code | hidden k2} a server issue the
 * local text does not have.
 */
public final class MergeCase
{
    /** A module of two procedures. */
    public static final List<String> MODULE = List.of(
        "Процедура РассчитатьСкидку(Заказ) Экспорт",
        "    Ставка = 5;",
        "    Итог = Заказ.Сумма * Ставка;",
        "    Заказ.Скидка = Итог;",
        "КонецПроцедуры",
        "",
        "Процедура ОтправитьУведомление(Заказ) Экспорт",
        "    Попыток = 3;",
        "    Сообщить(Заказ.Номер);",
        "КонецПроцедуры");

    public static final String PATH = "src/CommonModules/Orders/Module.bsl";

    public static final String SIZE = "bsl:MethodSize";

    public static final String MAGIC = "bsl:MagicNumber";

    public static final String UNUSED = "bsl:UnusedLocalVariable";

    /** A rule the live engine does not run. */
    public static final String EDT = "edt:module-structure";

    static final Set<String> LIVE_RULES = Set.of(SIZE, MAGIC, UNUSED);

    static final String ENGINE = "engine 1, profile 1";

    private SourceText text = text(MODULE);

    private LiveState liveState = LiveState.NOT_ANALYSED;

    private LiveAnalysis live;

    private Set<Integer> changedLines;

    private ServerLayer baseline;

    private ServerLayer mergeRequest;

    static List<String> insert(List<String> lines, int beforeLine, String... inserted)
    {
        List<String> result = new ArrayList<>(lines);
        result.addAll(beforeLine - 1, List.of(inserted));
        return result;
    }

    static List<String> replace(List<String> lines, int line, String replacement)
    {
        List<String> result = new ArrayList<>(lines);
        result.set(line - 1, replacement);
        return result;
    }

    static List<String> delete(List<String> lines, int first, int last)
    {
        List<String> result = new ArrayList<>(lines);
        result.subList(first - 1, last).clear();
        return result;
    }

    public static SourceText text(List<String> lines)
    {
        return SourceText.of(String.join("\n", lines));
    }

    public static SonarIssue server(String key, String rule, int line)
    {
        return new SonarIssue(key, rule, SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL, "demo:" + PATH,
            "Fix " + rule, line);
    }

    static SonarIssue hashed(String key, String rule, int line, List<String> lines)
    {
        return server(key, rule, line).withLocation(null, text(lines).hash(line));
    }

    public static SonarIssue live(String rule, int line)
    {
        return server("", rule, line);
    }

    static SonarIssue withMessage(SonarIssue issue, String message)
    {
        return new SonarIssue(issue.key(), issue.ruleKey(), issue.severity(), issue.type(), issue.componentKey(),
            message, issue.line()).withLocation(issue.range(), issue.lineHash());
    }

    static SonarIssue withRange(SonarIssue issue, int startColumn, int endColumn)
    {
        return issue.withLocation(new TextRange(issue.line(), startColumn, issue.line(), endColumn), "");
    }

    public static LiveAnalysis analysis(List<String> lines, SonarIssue... issues)
    {
        return new LiveAnalysis(ENGINE, text(lines), LIVE_RULES, List.of(issues));
    }

    static ServerLayer layer(AnalysedFile analysed, SonarIssue... issues)
    {
        return new ServerLayer(ListedIssues.of(List.of(issues)), true, analysed);
    }

    static AnalysedFile analysed(List<String> lines, SonarIssue... diagnostics)
    {
        return AnalysedFile.analysed(PATH, "r1", analysis(lines, diagnostics));
    }

    static AnalysedFile textOnly(List<String> lines, LiveState state)
    {
        return AnalysedFile.withText(PATH, "r1", text(lines), state);
    }

    MergeCase baseline(ServerLayer layer)
    {
        baseline = layer;
        return this;
    }

    MergeCase mergeRequest(ServerLayer layer)
    {
        mergeRequest = layer;
        return this;
    }

    MergeCase current(List<String> lines)
    {
        text = text(lines);
        return this;
    }

    MergeCase current(SourceText newText)
    {
        text = newText;
        return this;
    }

    /** Sets the current text together with its complete live result. */
    MergeCase current(List<String> lines, SonarIssue... diagnostics)
    {
        text = text(lines);
        return live(LiveState.COMPLETE, analysis(lines, diagnostics));
    }

    MergeCase live(LiveState state, LiveAnalysis analysis)
    {
        liveState = state;
        live = analysis;
        return this;
    }

    /** Sets the changed lines of the text of the live result. */
    MergeCase changedLines(Integer... lines)
    {
        changedLines = Set.of(lines);
        return this;
    }

    FileIssues merge()
    {
        return FileMerger.merge(
            new FileMergeInput(PATH, text, false, liveState, live, changedLines, baseline, mergeRequest));
    }

    FileIssues mergeDeleted()
    {
        return FileMerger.merge(new FileMergeInput(PATH, null, true, LiveState.NOT_ANALYSED, live, null, baseline,
            mergeRequest));
    }

    public static String describe(FileIssues file)
    {
        String hidden = file.hidden().stream().map(SonarIssue::key).sorted().collect(Collectors.joining(" "));
        return describe(file.issues()) + (hidden.isEmpty() ? "" : " | hidden " + hidden);
    }

    public static String describe(List<MergedIssue> issues)
    {
        return issues.stream().map(MergeCase::describe).collect(Collectors.joining(" "));
    }

    private static String describe(MergedIssue merged)
    {
        String rule = merged.issue().ruleKey().substring(merged.issue().ruleKey().indexOf(':') + 1);
        String name = switch (merged.novelty())
        {
            case KNOWN -> merged.id().value();
            case NEW -> "+" + rule;
            case UNVERIFIED -> "?" + rule;
        };
        String place = switch (merged.place())
        {
            case LINE -> String.valueOf(merged.issue().line());
            case REPORTED -> merged.issue().line() + "*";
            case UNKNOWN -> "?";
            default -> merged.place().name().toLowerCase(java.util.Locale.ROOT);
        };
        return name + '@' + place + (merged.inMergeRequest() ? "#" + merged.mergeRequestKey() : "")
            + (merged.stale() ? "~" : "");
    }
}
