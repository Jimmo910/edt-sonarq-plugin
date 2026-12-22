/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import ru.jimmo.edt.sonarq.core.localanalysis.DiagnosticsCatalog;
import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssueId;
import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.LiveMode;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.Novelty;
import ru.jimmo.edt.sonarq.core.merge.SeverityCounts;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.LayerStatus;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;

/** An invented trade configuration with issues of every kind. */
public final class Samples
{
    /** The path of the module with four issues. */
    public static final String ORDERS = "src/CommonModules/ЗаказыСервер/Module.bsl";

    /** The path of the module with two issues. */
    public static final String ORDER = "src/Documents/Заказ/ObjectModule.bsl";

    /** The path of a module the user did not change. */
    public static final String GOODS = "src/Catalogs/Товары/Forms/ФормаЭлемента/Module.bsl";

    /** When the list was loaded. */
    public static final Instant LOADED = Instant.parse("2026-12-22T17:12:00Z");

    private static final String REPOSITORY = "bsl-language-server:";

    private Samples()
    {
    }

    /** The clock of the tests: an hour after {@link #LOADED}. */
    public static Clock clock()
    {
        return Clock.fixed(LOADED.plusSeconds(3600), ZoneOffset.UTC);
    }

    /** A catalogue with one described rule. */
    public static RuleTexts rules()
    {
        return RuleTexts.of(List.of(
            new DiagnosticsCatalog.Entry("CreateQueryInCycle", "Выполнение запроса в цикле", String.join("\n",
                "Выполнение запроса в цикле (CreateQueryInCycle)", "Описание диагностики",
                "Каждый проход цикла обращается к базе. На документе из 500 строк это 500 запросов.",
                "Как исправить", "Вынесите запрос из цикла и получите данные одним запросом.",
                "Запрос.УстановитьПараметр(\"Товары\", Товары);", "Выборка = Запрос.Выполнить().Выбрать();",
                "Сниппеты", "Экранирование кода", "// BSLLS:CreateQueryInCycle-off")),
            new DiagnosticsCatalog.Entry("Typo", "Опечатка", "")));
    }

    /** One issue of any kind. */
    public static MergedIssue issue(String path, SonarSeverity severity, String message, int line, String rule,
        IssueOrigin origin, IssuePlace place, Novelty novelty, boolean stale)
    {
        String key = path + '#' + rule + '#' + message + '#' + line;
        boolean hasLine = place == IssuePlace.LINE || place == IssuePlace.REPORTED;
        SonarIssue issue = new SonarIssue(key, REPOSITORY + rule, severity, SonarIssueType.CODE_SMELL,
            "trade:" + path, message, hasLine ? line : 0);
        String shownPath = place == IssuePlace.PROJECT || place == IssuePlace.OUTSIDE ? null : path;
        return new MergedIssue(new IssueId(origin, key), shownPath, issue, origin, place, line, null, novelty,
            stale);
    }

    /** An issue of the server at a verified line. */
    public static MergedIssue server(String path, SonarSeverity severity, String message, int line, String rule)
    {
        return issue(path, severity, message, line, rule, IssueOrigin.SERVER, IssuePlace.LINE, Novelty.KNOWN,
            false);
    }

    /** An issue only the live analysis knows. */
    public static MergedIssue live(String path, SonarSeverity severity, String message, int line, String rule)
    {
        return issue(path, severity, message, line, rule, IssueOrigin.LIVE, IssuePlace.LINE, Novelty.NEW, false);
    }

    /** Live issues of a module there is no list to compare with. */
    public static List<MergedIssue> unverified(String path)
    {
        return List.of(
            issue(path, SonarSeverity.CRITICAL, "Запрос выполняется в цикле", 12, "CreateQueryInCycle",
                IssueOrigin.LIVE, IssuePlace.LINE, Novelty.UNVERIFIED, false),
            issue(path, SonarSeverity.MINOR, "Перенесите выражение на новую строку", 31, "OneStatementPerLine",
                IssueOrigin.LIVE, IssuePlace.LINE, Novelty.UNVERIFIED, false));
    }

    /** Two issues of different modules with the same identity, as the live analysis gives them to equal code. */
    public static List<MergedIssue> twins()
    {
        IssueId id = new IssueId(IssueOrigin.LIVE, "twin");
        return List.of(ORDERS, ORDER).stream().map(path ->
        {
            MergedIssue issue = live(path, SonarSeverity.MAJOR, "Одинаковый код", 10, "Twin");
            return new MergedIssue(id, path, issue.issue(), issue.origin(), issue.place(), 10, null,
                issue.novelty(), false);
        }).toList();
    }

    /** A file with its issues, compared with the server. */
    public static FileIssues file(String path, LiveState live, int fixed, List<MergedIssue> issues)
    {
        return file(path, live, LiveMode.COMPARED, false, fixed, issues);
    }

    /** A file with its issues. */
    public static FileIssues file(String path, LiveState live, LiveMode mode, boolean stale, int fixed,
        List<MergedIssue> issues)
    {
        List<SonarIssue> hidden = new ArrayList<>();
        for (int i = 0; i < fixed; i++)
        {
            hidden.add(server(path, SonarSeverity.MAJOR, "Исправлено " + i, i + 1, "Fixed").issue());
        }
        return new FileIssues(path, null, issues, hidden, live, mode, stale,
            SeverityCounts.of(issues));
    }

    /** The state of a list read completely. */
    public static LayerStatus loaded(int total)
    {
        return new LayerStatus("main", "1", "abc", Completeness.COMPLETE, Completeness.COMPLETE,
            false, total, total, LOADED);
    }

    /** A snapshot of a loaded branch. */
    public static ProjectIssuesSnapshot snapshot(LayerStatus baseline, List<MergedIssue> withoutFile,
        List<FileIssues> files)
    {
        TreeMap<String, FileIssues> byPath = new TreeMap<>();
        files.forEach(file -> byPath.put(file.path(), file));
        return new ProjectIssuesSnapshot(1, byPath, withoutFile, baseline, LayerStatus.NOT_LOADED);
    }

    /** The issues of the changed common module. */
    public static FileIssues orders()
    {
        return file(ORDERS, LiveState.COMPLETE, 3, List.of(
            live(ORDERS, SonarSeverity.CRITICAL, "Запрос выполняется в цикле", 47, "CreateQueryInCycle"),
            live(ORDERS, SonarSeverity.MAJOR, "Используйте СообщитьПользователю вместо Сообщить", 53,
                "DeprecatedMessage"),
            server(ORDERS, SonarSeverity.MAJOR, "Когнитивная сложность метода 24, допустимо 15", 88,
                "CognitiveComplexity"),
            server(ORDERS, SonarSeverity.INFO, "Возможная опечатка в \"Остатаки\"", 120, "Typo")));
    }

    /** The issues of the changed document. */
    public static FileIssues order()
    {
        return file(ORDER, LiveState.COMPLETE, 0, List.of(
            server(ORDER, SonarSeverity.BLOCKER, "Транзакция не завершается при ошибке", 64,
                "BeginTransactionBeforeTryCatch"),
            server(ORDER, SonarSeverity.MAJOR, "Повторяется строка \"Склад\"", 71, "DuplicateStringLiteral")));
    }

    /** The issues of a module that was not changed, one of every unusual kind. */
    public static FileIssues goods()
    {
        return file(GOODS, LiveState.NOT_ANALYSED, 0, List.of(
            issue(GOODS, SonarSeverity.MAJOR, "Слишком длинная строка", 12, "LineLength", IssueOrigin.SERVER,
                IssuePlace.REPORTED, Novelty.KNOWN, false),
            issue(GOODS, SonarSeverity.MINOR, "Неиспользуемая локальная переменная", 30, "UnusedLocalVariable",
                IssueOrigin.SERVER, IssuePlace.LINE, Novelty.KNOWN, true),
            issue(GOODS, SonarSeverity.CRITICAL, "Пустая ветка условия", 44, "IfElseIfEndsWithElse",
                IssueOrigin.LIVE, IssuePlace.LINE, Novelty.UNVERIFIED, false),
            issue(GOODS, SonarSeverity.MAJOR, "В модуле нет областей", 0, "MissingRegion", IssueOrigin.SERVER,
                IssuePlace.FILE, Novelty.KNOWN, false),
            issue(GOODS, SonarSeverity.MAJOR, "Метод не описан", 77, "MissingDescription", IssueOrigin.SERVER,
                IssuePlace.UNKNOWN, Novelty.KNOWN, false)));
    }

    /** An issue of the project itself and one of a file outside it. */
    public static List<MergedIssue> withoutFile()
    {
        return List.of(
            issue("", SonarSeverity.INFO, "В проекте нет описания", 0, "ProjectDescription", IssueOrigin.SERVER,
                IssuePlace.PROJECT, Novelty.KNOWN, false),
            issue("tools/Сборка.os", SonarSeverity.MINOR, "Лишний пробел", 5, "Spaces", IssueOrigin.SERVER,
                IssuePlace.OUTSIDE, Novelty.KNOWN, false));
    }

    /** The view of the mockup: two changed modules, a merge request, the live analysis works. */
    public static ViewInput input()
    {
        ScopeOption request = ScopeOption.mergeRequest("mr-147", "147", "Остатки по складам");
        return ViewInput.of("Торговля")
            .withProjects(List.of(new ProjectOption("trade", "Торговля"), new ProjectOption("shop", "Магазин")))
            .withScope(request, List.of(request, ScopeOption.branch("main", "main")))
            .withSnapshot(snapshot(loaded(13), withoutFile(), List.of(orders(), order(), goods())))
            .withOpenFile(ORDERS).withChanges(ChangeScope.of(Set.of(ORDERS, ORDER))).withLive(LiveStatus.READY);
    }

    /** A project with many issues, ten in every module. */
    public static ProjectIssuesSnapshot large(int count)
    {
        return large(count, 10);
    }

    /** A project with many issues, equally many in every module. */
    public static ProjectIssuesSnapshot large(int count, int inModule)
    {
        SonarSeverity[] severities = SonarSeverity.values();
        List<FileIssues> files = new ArrayList<>();
        for (int module = 0; module < count / inModule; module++)
        {
            String path = "src/CommonModules/Модуль" + (10000 + module) + "/Module.bsl";
            List<MergedIssue> issues = new ArrayList<>();
            for (int i = 0; i < inModule; i++)
            {
                issues.add(server(path, severities[i % severities.length],
                    "Замечание " + i + " модуля " + module, 10 * i + 1, "Rule" + (module + i) % 90));
            }
            files.add(file(path, LiveState.NOT_ANALYSED, 0, issues));
        }
        return snapshot(loaded(count), List.of(), files);
    }
}
