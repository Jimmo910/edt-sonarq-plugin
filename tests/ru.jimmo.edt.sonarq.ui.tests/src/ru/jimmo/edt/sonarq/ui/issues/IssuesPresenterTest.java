/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToIntFunction;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.localanalysis.CheckStage;
import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.LiveMode;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.Novelty;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.scope.LocalChanges;
import ru.jimmo.edt.sonarq.core.state.ChangeScope;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.LayerStatus;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.issues.ConnectionStatus.Kind;
import ru.jimmo.edt.sonarq.ui.issues.HeaderModel.Dot;

/** What the view shows in every situation. */
public class IssuesPresenterTest
{
    /** Generous for a busy build machine; a quarter of a second is already noticeable. */
    private static final Duration FILTER_BOUND = Duration.ofMillis(700);

    private static final ViewChoices WHOLE = ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT);

    private RussianTexts russian;

    private IssuesPresenter presenter;

    @Before
    public void setUp()
    {
        russian = new RussianTexts();
        presenter = new IssuesPresenter(Samples.rules(), Samples.clock());
    }

    @After
    public void tearDown()
    {
        russian.close();
    }

    private ViewModel mine(ViewInput input)
    {
        return presenter.present(input, ViewChoices.DEFAULT);
    }

    // Header

    @Test
    public void theHeaderSaysWhereTheListComesFrom()
    {
        HeaderModel header = mine(Samples.input()).header();
        assertEquals("Торговля", header.project());
        assertEquals("Merge request 147: Остатки по складам", header.scope());
        assertEquals("С сервера в 17:12, изменённые модули проверяются на лету", header.state());
        assertEquals("17:12", header.shortState());
        assertEquals(Dot.GOOD, header.dot());
        assertEquals("MR 147: Остатки по складам", header.shortScope());
        assertEquals("Ветка main", ScopeOption.branch("main", "main").label());
    }

    @Test
    public void anOlderListShowsItsDate()
    {
        LayerStatus old = new LayerStatus("main", "1", "abc", Completeness.COMPLETE, Completeness.COMPLETE, false, 4, 4,
            Samples.LOADED.minus(Duration.ofDays(1)));
        HeaderModel header = mine(Samples.input().withLive(LiveStatus.OFF)
            .withSnapshot(Samples.snapshot(old, List.of(), List.of(Samples.orders())))).header();
        assertEquals("С сервера 21 декабря в 17:12", header.state());
        assertEquals("21 декабря, 17:12", header.shortState());
    }

    @Test
    public void theHeaderShowsTheStateOfTheLiveAnalysis()
    {
        HeaderModel preparing = mine(Samples.input().withLive(LiveStatus.PREPARING)).header();
        assertEquals("С сервера в 17:12. Готовим проверку на лету, это может занять минуту", preparing.state());
        assertEquals(Dot.BUSY, preparing.dot());
        HeaderModel failed = mine(Samples.input().withLive(LiveStatus.failed("Не хватило памяти"))).header();
        assertEquals("С сервера в 17:12, проверка на лету не работает", failed.state());
        assertEquals(Dot.WARNING, failed.dot());
    }

    @Test
    public void aRefreshKeepsTheListAndCanBeCancelled()
    {
        ViewModel model = mine(Samples.input().withProgress(new RefreshProgress(2100, 4560)));
        assertNull(model.page());
        assertEquals("Обновляем список: 2100 из 4560", model.header().state());
        assertEquals("2100 из 4560", model.header().shortState());
        assertTrue(model.header().refreshing());
    }

    @Test
    public void theLoadingOfAnotherBranchNamesIt()
    {
        HeaderModel branch = loading(0, ScopeOption.branch("b", "release"));
        assertEquals("Загружаем ветку release", branch.state());
        assertEquals("Загружаем ветку", branch.shortState());
        assertEquals("the shown list is still the old one", "Merge request 147: Остатки по складам",
            branch.scope());
        assertEquals("Загружаем ветку release: 2100 из 4560",
            loading(4560, ScopeOption.branch("b", "release")).state());
        HeaderModel request = loading(4560, ScopeOption.mergeRequest("r", "113", "113"));
        assertEquals("the numbers may be those of its branch", "Загружаем MR 113", request.state());
        assertEquals("Загружаем MR 113", request.shortState());
    }

    private HeaderModel loading(int total, ScopeOption scope)
    {
        return mine(Samples.input().withProgress(new RefreshProgress(2100, total, false, null, scope, null))).header();
    }

    @Test
    public void missingHotspotsAreNamedOnlyInTheTooltip()
    {
        assertEquals("С сервера в 17:12\nПотенциальные уязвимости сервер не показывает.", hint(null));
        assertEquals("С сервера в 17:12\nПотенциальные уязвимости загружены не полностью.",
            hint(Completeness.PARTIAL));
        assertEquals("С сервера в 17:12", hint(Completeness.COMPLETE));
    }

    private String hint(Completeness hotspots)
    {
        LayerStatus status = new LayerStatus("main", "1", "abc", Completeness.COMPLETE, hotspots, false, 4, 4,
            Samples.LOADED);
        ViewModel model = mine(Samples.input().withLive(LiveStatus.OFF)
            .withSnapshot(Samples.snapshot(status, List.of(), List.of(Samples.orders()))));
        assertNull(model.banner());
        assertEquals(Dot.GOOD, model.header().dot());
        return model.header().stateHint();
    }

    @Test
    public void everyReasonOfGitHasAText()
    {
        assertEquals(ChangesProblem.NONE, ChangesProblem.of(null));
        for (LocalChanges.Problem problem : LocalChanges.Problem.values())
        {
            assertFalse(ChangesProblem.of(problem) == ChangesProblem.NONE);
        }
    }

    @Test
    public void anOutdatedListIsMarked()
    {
        LayerStatus stale = new LayerStatus("main", "1", "abc", Completeness.COMPLETE, Completeness.COMPLETE,
            true, 4, 4, Samples.LOADED);
        HeaderModel header =
            mine(Samples.input().withSnapshot(Samples.snapshot(stale, List.of(), List.of(Samples.orders()))))
                .header();
        assertEquals("Список от 17:12, мог устареть", header.state());
        assertEquals(Dot.WARNING, header.dot());
    }

    // Tabs, switches, groups

    @Test
    public void myChangesAreOpenFirstAndTabsHaveCounts()
    {
        ViewModel model = mine(Samples.input());
        assertEquals(List.of("Открытый модуль 4", "Мои изменения 6", "Весь проект 13"),
            model.tabs().stream().map(TabModel::label).toList());
        assertEquals(List.of("Модуль 4", "Мои 6", "Проект 13"),
            model.tabs().stream().map(TabModel::shortLabel).toList());
        assertTrue(model.tabs().get(1).selected());
        assertEquals(List.of("Общий модуль ЗаказыСервер", "Документ Заказ, модуль объекта"),
            model.list().groups().stream().map(IssueGroup::title).toList());
        assertEquals(Samples.ORDERS, model.list().groups().getFirst().tooltip());
    }

    @Test
    public void newIssuesComeFirstInMyChanges()
    {
        ViewInput input = changed(
            Samples.file(Samples.ORDERS, LiveState.COMPLETE, 0,
                List.of(Samples.server(Samples.ORDERS, SonarSeverity.MAJOR, "Раз", 1, "Rule"))),
            Samples.file(Samples.ORDER, LiveState.COMPLETE, 0,
                List.of(Samples.server(Samples.ORDER, SonarSeverity.MAJOR, "Два", 5, "Rule"),
                    Samples.live(Samples.ORDER, SonarSeverity.MAJOR, "Три", 30, "Rule"),
                    Samples.server(Samples.ORDER, SonarSeverity.MAJOR, "Четыре", 40, "Rule"),
                    Samples.live(Samples.ORDER, SonarSeverity.MAJOR, "Пять", 50, "Rule"))));
        assertEquals(List.of(List.of(30, 50, 5, 40), List.of(1)), lines(mine(input)));
        assertEquals(List.of(List.of(30, 50, 1, 5, 40)),
            lines(presenter.present(input, ViewChoices.DEFAULT.withGrouping(Grouping.RULE))));
        assertEquals("the whole project keeps its order", List.of(1),
            lines(presenter.present(input, WHOLE)).get(1));
        assertEquals(List.of(5, 30, 40, 50), lines(presenter.present(input, WHOLE)).get(2));
    }

    @Test
    public void theFlatListHasTheNewOnesFirstAndTheMostSevereFirstAmongThem()
    {
        ViewChoices flat = ViewChoices.DEFAULT.withGrouping(Grouping.NONE);
        assertEquals(List.of(List.of(47, 53, 64, 88, 71, 120)), lines(presenter.present(Samples.input(), flat)));
        assertEquals("the whole project goes by severity only", 64, presenter
            .present(Samples.input(), flat.withTab(IssuesTab.WHOLE_PROJECT)).list().groups().getFirst().issues()
            .getFirst().issue().line());
    }

    private static List<List<Integer>> lines(ViewModel model)
    {
        return model.list().groups().stream()
            .map(group -> group.issues().stream().map(issue -> issue.issue().line()).toList()).toList();
    }

    @Test
    public void theOpenModuleNeedsNoGroup()
    {
        ViewChoices module = ViewChoices.DEFAULT.withTab(IssuesTab.OPEN_MODULE);
        IssueList list = presenter.present(Samples.input(), module).list();
        assertTrue(list.flat());
        assertEquals("a grouping by module, so its column is not shown", Grouping.MODULE, list.grouping());
        assertEquals(List.of(List.of(47, 53, 88, 120)), lines(presenter.present(Samples.input(), module)));
        assertTrue("the rows cannot be folded",
            presenter.present(Samples.input(), module.withExpansion("all", false)).list().groups().getFirst()
                .expanded());
        assertFalse(presenter.present(Samples.input(), module.withGrouping(Grouping.RULE)).list().flat());
        assertFalse(mine(Samples.input()).list().flat());
    }

    @Test
    public void switchesCountTheIssuesOfTheOpenTab()
    {
        assertEquals(List.of(1, 1, 3, 1), chips(mine(Samples.input())));
        assertEquals(List.of(0, 1, 2, 1), chips(presenter.present(Samples.input(),
            ViewChoices.DEFAULT.withTab(IssuesTab.OPEN_MODULE))));
        ViewModel hidden = presenter.present(Samples.input(), ViewChoices.DEFAULT.toggled(SeverityGroup.MAJOR));
        assertEquals("a switched off severity keeps its count", List.of(1, 1, 3, 1), chips(hidden));
        assertFalse(hidden.chips().get(2).enabled());
        assertEquals(3, hidden.list().shown());
        assertTrue(hidden.status(), hidden.status().startsWith("Показано 3 из 6. "));
    }

    private static List<Integer> chips(ViewModel model)
    {
        return model.chips().stream().map(ChipModel::count).toList();
    }

    @Test
    public void theSearchLooksIntoTheMessageTheModuleAndTheRule()
    {
        assertEquals(1, search("цикле"));
        assertEquals(2, search("документ заказ"));
        assertEquals("every word has to match", 1, search("заказ ТРАНЗАКЦИЯ"));
        assertEquals(1, search("cognitive"));
        assertEquals("the repository of the rule is not searched", 0, search("bsl-language"));
        assertEquals(6, search("  "));
    }

    private int search(String text)
    {
        return presenter.present(Samples.input(), ViewChoices.DEFAULT.withSearch(text)).list().shown();
    }

    @Test
    public void rulesAreGroupedByNameTheMostFrequentFirst()
    {
        ViewInput input = Samples.input().withSnapshot(Samples.snapshot(Samples.loaded(3), List.of(),
            List.of(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 0,
                List.of(Samples.server(Samples.ORDERS, SonarSeverity.MAJOR, "Раз", 1, "Unknown"),
                    Samples.server(Samples.ORDERS, SonarSeverity.MAJOR, "Два", 2, "CreateQueryInCycle"),
                    Samples.server(Samples.ORDERS, SonarSeverity.MAJOR, "Три", 3, "CreateQueryInCycle"))))));
        List<IssueGroup> groups =
            presenter.present(input, ViewChoices.DEFAULT.withGrouping(Grouping.RULE)).list().groups();
        assertEquals(List.of("Выполнение запроса в цикле", "Unknown"),
            groups.stream().map(IssueGroup::title).toList());
        assertEquals("bsl-language-server:CreateQueryInCycle", groups.getFirst().tooltip());
        assertEquals("the key follows the name, but is not written twice", List.of("CreateQueryInCycle", ""),
            groups.stream().map(IssueGroup::detail).toList());
    }

    @Test
    public void severitiesAreGroupedAndTheFlatListStartsWithTheMostSevere()
    {
        IssueList bySeverity =
            presenter.present(Samples.input(), ViewChoices.DEFAULT.withGrouping(Grouping.SEVERITY)).list();
        assertEquals(List.of("Блокирующие", "Критичные", "Важные", "Прочие"),
            bySeverity.groups().stream().map(IssueGroup::title).toList());
        IssueList flat = presenter.present(Samples.input(), ViewChoices.DEFAULT.withGrouping(Grouping.NONE)).list();
        assertEquals(1, flat.groups().size());
        assertEquals("a new one", SonarSeverity.CRITICAL,
            flat.groups().getFirst().issues().getFirst().issue().severity());
        assertEquals(6, flat.shown());
    }

    @Test
    public void issuesWithoutAFileHaveTheirOwnGroups()
    {
        List<IssueGroup> groups = presenter.present(Samples.input(), WHOLE).list().groups();
        assertEquals(List.of("Проект целиком", "Файлы вне проекта EDT"),
            groups.subList(3, 5).stream().map(IssueGroup::title).toList());
    }

    @Test
    public void aLongListStartsCollapsedAndRemembersWhatTheUserExpanded()
    {
        ViewInput input = Samples.input().withSnapshot(Samples.large(1000));
        assertTrue(presenter.present(input, WHOLE).list().groups().stream().noneMatch(IssueGroup::expanded));
        String key = presenter.present(input, WHOLE).list().groups().get(5).key();
        IssueList list = presenter.present(input, WHOLE.withExpansion(key, true)).list();
        assertTrue(list.groups().get(5).expanded());
        assertFalse(list.groups().get(4).expanded());
        assertTrue("a short result of a search is expanded",
            presenter.present(input, WHOLE.withSearch("Модуль10007")).list().groups().getFirst().expanded());
    }

    // Rows and details

    @Test
    public void aRowNamesItsOriginInWords()
    {
        List<MergedIssue> goods = Samples.goods().issues();
        RowTexts reported = row(goods.get(0));
        assertEquals("с сервера", reported.originName());
        assertEquals("стр. 12", reported.line());
        assertTrue(reported.lineHint(), reported.lineHint().contains("могла сдвинуться"));
        assertEquals("устарело", row(goods.get(1)).originName());
        assertEquals("не проверено", row(goods.get(2)).originName());
        assertEquals("на лету", row(Samples.orders().issues().getFirst()).originName());
        for (MergedIssue issue : goods)
        {
            assertFalse(row(issue).originHint().isEmpty());
        }
        assertEquals("LineLength", reported.rule());
        assertEquals("bsl-language-server:LineLength", reported.ruleHint());
        assertEquals("Выполнение запроса в цикле\nbsl-language-server:CreateQueryInCycle",
            row(Samples.orders().issues().getFirst()).ruleHint());
    }

    private RowTexts row(MergedIssue issue)
    {
        return presenter.row(issue, Samples.input());
    }

    @Test
    public void issuesWithoutALineExplainWhyAndCannotBeSuppressed()
    {
        List<MergedIssue> goods = Samples.goods().issues();
        MergedIssue unknown = goods.get(4);
        assertEquals("Код изменился, и строку найти не удалось. При анализе это была строка 77",
            row(unknown).lineHint());
        List<MergedIssue> special =
            List.of(goods.get(3), unknown, Samples.withoutFile().get(0), Samples.withoutFile().get(1));
        for (MergedIssue issue : special)
        {
            assertEquals("–", row(issue).line());
            assertFalse(row(issue).lineHint().isEmpty());
            assertFalse(presenter.details(issue, Samples.input()).canSuppress());
        }
        assertEquals("Открыть модуль", presenter.details(goods.get(3), Samples.input()).openLabel());
        assertTrue(presenter.details(goods.get(3), Samples.input()).canOpen());
        assertFalse(presenter.details(Samples.withoutFile().get(1), Samples.input()).canOpen());
        assertTrue(presenter.details(goods.get(0), Samples.input()).canSuppress());
    }

    @Test
    public void theDetailsExplainTheIssueAndTheRule()
    {
        IssueDetails details = presenter.details(Samples.orders().issues().getFirst(), Samples.input());
        assertEquals("Запрос выполняется в цикле", details.title());
        assertEquals("Критичное, строка 47, найдено на лету. На сервере этого замечания ещё нет.",
            details.facts());
        assertEquals(List.of(TextBlock.Kind.PARAGRAPH, TextBlock.Kind.HEADING, TextBlock.Kind.PARAGRAPH,
            TextBlock.Kind.CODE), details.description().stream().map(TextBlock::kind).toList());
        IssueDetails unknown = presenter.details(Samples.orders().issues().get(1), Samples.input());
        assertEquals(1, unknown.description().size());
        IssueDetails stale = presenter.details(Samples.goods().issues().get(1), Samples.input());
        assertEquals("Незначительное, строка 30, найдено на сервере. Замечание могло устареть.", stale.facts());
    }

    @Test
    public void withoutAServerNothingIsSaidAboutIt()
    {
        ViewInput input = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER).withSnapshot(
            Samples.snapshot(LayerStatus.NOT_LOADED, List.of(), List.of(Samples.orders())));
        MergedIssue issue = Samples.orders().issues().getFirst();
        assertEquals("Критичное, строка 47, найдено на лету.", presenter.details(issue, input).facts());
        assertEquals("Найдено на лету в вашем тексте", presenter.row(issue, input).originHint());
        ViewModel model = mine(input);
        assertNull(model.page());
        assertEquals("Без сервера, изменённые модули проверяются на лету", model.header().state());
        assertNull("no branch of the server", model.header().scope());
        assertFalse(model.status(), model.status().contains("Исправлено"));
    }

    @Test
    public void withoutAServerALiveIssueIsNotCalledUnverified()
    {
        MergedIssue issue = Samples.unverified(Samples.ORDER).getFirst();
        assertEquals("не проверено", row(issue).originName());
        ViewInput checked = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER);
        for (ViewInput input : List.of(checked, unchecked()))
        {
            assertEquals("на лету", presenter.row(issue, input).originName());
            assertEquals("Найдено на лету в вашем тексте", presenter.row(issue, input).originHint());
            assertEquals("Критичное, строка 12, найдено на лету.", presenter.details(issue, input).facts());
        }
    }

    /** Nobody works with a server or has checked the project; the live analysis found issues in one module. */
    private static ViewInput unchecked()
    {
        FileIssues file = Samples.file(Samples.ORDER, LiveState.COMPLETE, LiveMode.STANDALONE, false, 0,
            Samples.unverified(Samples.ORDER));
        return Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER).withOpenFile(Samples.ORDER)
            .withSnapshot(Samples.snapshot(LayerStatus.NOT_LOADED, List.of(), List.of(file)));
    }

    @Test
    public void aProjectNobodyCheckedHasNoZero()
    {
        ViewInput nothing = unchecked().withOpenFile(null).withUnknownChanges(ChangesProblem.NO_GIT)
            .withSnapshot(Samples.snapshot(LayerStatus.NOT_LOADED, List.of(), List.of()));
        ViewModel model = mine(nothing);
        assertEquals(List.of("Открытый модуль", "Мои изменения", "Весь проект"),
            model.tabs().stream().map(TabModel::label).toList());
        assertEquals("Весь проект ещё не проверялся.", model.status());
        assertEquals("Ваши изменения неизвестны", model.page().title());
        assertEquals(List.of(UserCommand.CHECK_PROJECT), commands(model.page().actions()));
        assertEquals(List.of("Проекта нет в git, сравнить модули не с чем. Здесь появятся модули, которые вы измените.",
            "Весь проект ещё не проверялся."), model.page().lines());
        assertEquals("Весь проект ещё не проверялся", presenter.present(nothing, WHOLE).page().title());

        ViewModel live = presenter.present(unchecked(), WHOLE);
        assertEquals("Весь проект 2", live.tabs().get(2).label());
        assertTrue(live.status(), live.status().endsWith("Весь проект ещё не проверялся."));
    }

    @Test
    public void withoutGitTheChangesOfThisSessionAreShown()
    {
        ViewInput input = unchecked().withEditedOnly(Set.of(Samples.ORDER), ChangesProblem.NO_GIT);
        ViewModel model = mine(input);
        assertEquals(2, model.list().shown());
        assertEquals("Мои изменения 2", model.tabs().get(1).label());
        assertEquals("В изменённых модулях: 2 замечания. Проекта нет в git, сравнить модули не с чем. "
            + "Показаны только модули, изменённые в этом сеансе.", model.status());
        PageModel clean = mine(input.withSnapshot(Samples.snapshot(LayerStatus.NOT_LOADED, List.of(),
            List.of(Samples.file(Samples.ORDER, LiveState.COMPLETE, LiveMode.STANDALONE, false, 0, List.of())))))
                .page();
        assertEquals("В модулях, изменённых в этом сеансе, замечаний нет", clean.title());
        assertEquals("Проекта нет в git, сравнить модули не с чем.", clean.lines().getLast());
    }

    @Test
    public void onlyMyChangesSayThatTheyAreOfThisSession()
    {
        ViewInput input = Samples.input().withEditedOnly(Set.of(Samples.ORDERS), ChangesProblem.NO_GIT);
        for (IssuesTab tab : IssuesTab.values())
        {
            String status = presenter.present(input, ViewChoices.DEFAULT.withTab(tab)).status();
            assertEquals(status, tab == IssuesTab.MY_CHANGES, status.contains("в этом сеансе"));
        }
    }

    @Test
    public void aModuleOfThisSessionWithoutAResultIsNotCalledClean()
    {
        ViewInput input = unchecked().withEditedOnly(Set.of(Samples.ORDER, Samples.ORDERS), ChangesProblem.NO_GIT)
            .withModules(Set.of(Samples.ORDER, Samples.ORDERS), Set.of());
        FileIssues checked =
            Samples.file(Samples.ORDER, LiveState.COMPLETE, LiveMode.STANDALONE, false, 0, List.of());
        ViewModel model =
            mine(input.withSnapshot(Samples.snapshot(LayerStatus.NOT_LOADED, List.of(), List.of(checked))));
        assertEquals("Проверяем ваши изменения", model.page().title());
        assertTrue(model.page().lines().getFirst(), model.page().lines().getFirst().contains("1 из 2"));
        assertFalse(model.status(), model.status().contains("замечаний нет"));

        ViewModel nothing = mine(input.withSnapshot(ProjectIssuesSnapshot.EMPTY));
        assertEquals("Проверяем ваши изменения", nothing.page().title());
    }

    /** Two changed modules: one is clean, about the other one the live analysis has said nothing. */
    private static List<ViewInput> oneUnread()
    {
        FileIssues checked =
            Samples.file(Samples.ORDER, LiveState.COMPLETE, LiveMode.STANDALONE, false, 0, List.of());
        Set<String> both = Set.of(Samples.ORDER, Samples.ORDERS);
        ViewInput alone = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER)
            .withSnapshot(Samples.snapshot(LayerStatus.NOT_LOADED, List.of(), List.of(checked)));
        ViewInput listed = Samples.input().withSnapshot(Samples.snapshot(Samples.loaded(0), List.of(),
            List.of(Samples.file(Samples.ORDER, LiveState.COMPLETE, 0, List.of()))));
        return List.of(alone.withEditedOnly(both, ChangesProblem.NO_GIT), alone.withChanges(ChangeScope.of(both)),
            listed.withEditedOnly(both, ChangesProblem.NO_GIT), listed.withChanges(ChangeScope.of(both)));
    }

    @Test
    public void aChangedModuleWithoutAResultIsNeverCalledClean()
    {
        for (ViewInput unread : oneUnread())
        {
            ViewInput input =
                unread.withOpenFile(Samples.ORDERS).withModules(Set.of(Samples.ORDER, Samples.ORDERS), Set.of());
            for (LiveStatus live : List.of(LiveStatus.READY, LiveStatus.PREPARING))
            {
                ViewModel model = mine(input.withLive(live));
                assertEquals("Проверяем ваши изменения", model.page().title());
                assertEquals("Проверка 1 модуля не закончена.", model.shortStatus());
                assertEquals("Проверяем этот модуль", module(input.withLive(live)).title());
            }
            for (LiveStatus live : List.of(LiveStatus.failed("Не хватило памяти"), LiveStatus.OFF))
            {
                PageModel page = mine(input.withLive(live)).page();
                assertEquals("Проверка не закончена", page.title());
                assertEquals(List.of("Проверено модулей: 1 из 2."), page.lines());
                assertEquals("Проверка не закончена", module(input.withLive(live)).title());
            }
            for (LiveStatus live : List.of(LiveStatus.READY, LiveStatus.PREPARING, LiveStatus.failed(null),
                LiveStatus.OFF, LiveStatus.DISABLED))
            {
                for (IssuesTab tab : IssuesTab.values())
                {
                    ViewModel model = presenter.present(input.withLive(live), ViewChoices.DEFAULT.withTab(tab));
                    for (String clean : List.of("В ваших изменениях замечаний нет", "В этом модуле замечаний нет",
                        "В модулях, изменённых в этом сеансе, замечаний нет", "В проекте замечаний нет"))
                    {
                        assertFalse(live + " " + tab, clean.equals(model.page().title()));
                    }
                }
            }
        }
    }

    @Test
    public void anUnsavedModuleIsNotCalledCleanBeforeTheChangesAreKnown()
    {
        ViewInput input = Samples.input().withSnapshot(Samples.snapshot(Samples.loaded(0), List.of(), List.of()))
            .withUnknownChanges(ChangesProblem.CALCULATING).withModules(Set.of(Samples.ORDERS), Set.of());
        assertEquals("Проверяем этот модуль", module(input).title());
        assertEquals("На сервере замечаний к проекту нет",
            presenter.present(input.withLive(LiveStatus.DISABLED), WHOLE).page().title());
        assertTrue(module(input.withLive(LiveStatus.DISABLED)).title().startsWith("На сервере замечаний к"));
    }

    @Test
    public void leftOutModulesCountAsNotChecked()
    {
        String note = "Проверяем на лету первые 1 изменённых модулей из 2";
        for (ViewInput unread : oneUnread())
        {
            ViewModel model = mine(unread.withModules(Set.of(Samples.ORDER), Set.of(Samples.ORDERS))
                .withLive(new LiveStatus(LiveStatus.Kind.READY, note)));
            assertEquals("Проверка не закончена", model.page().title());
            assertEquals(List.of("Проверено модулей: 1 из 2.", note + "."), model.page().lines());
            assertTrue(model.status(), model.status().startsWith("Проверка 1 модуля не закончена."));
        }
    }

    @Test
    public void anIssueIsCopiedAsText()
    {
        assertEquals(String.join(System.lineSeparator(), "Критичное: Запрос выполняется в цикле",
            "Общий модуль ЗаказыСервер, стр. 47 (" + Samples.ORDERS + ")",
            "Правило CreateQueryInCycle, на лету"),
            presenter.copyText(Samples.orders().issues().getFirst(), Samples.input()));
    }

    // Status

    @Test
    public void theStatusCountsMyChanges()
    {
        assertEquals("В изменённых модулях: 6 замечаний, из них 2 новых. Исправлено с последнего анализа: 3.",
            mine(Samples.input()).status());
        assertEquals("В изменённых модулях: 6 замечаний, из них 2 новых. Исправлено: 3.",
            mine(Samples.input()).shortStatus());
        assertEquals("Во всём проекте: 13 замечаний.",
            presenter.present(Samples.input().withUnknownChanges(ChangesProblem.NO_GIT), WHOLE).status());
    }

    @Test
    public void onlyTheTabOfMyChangesSumsThemUp()
    {
        ViewInput clean = changed(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 0, List.of()),
            Samples.file(Samples.ORDER, LiveState.COMPLETE, 0, List.of()));
        assertEquals("В изменённых модулях замечаний нет.", mine(clean).status());
        for (IssuesTab tab : List.of(IssuesTab.OPEN_MODULE, IssuesTab.WHOLE_PROJECT))
        {
            ViewChoices choices = ViewChoices.DEFAULT.withTab(tab);
            ViewModel silent = presenter.present(clean, choices);
            assertEquals("", silent.status());
            assertEquals("", silent.shortStatus());
            assertEquals("", silent.statusHint());
            assertEquals("Исправлено с последнего анализа: 3.",
                presenter.present(Samples.input(), choices).status());
        }
    }

    @Test
    public void theOtherTabsKeepTheRestrictions()
    {
        FileIssues broken = Samples.file(Samples.ORDER, LiveState.FAILED, LiveMode.COMPARED, true, 1, List.of());
        ViewModel model = presenter.present(changed(broken), WHOLE);
        assertEquals("Проверка 1 модуля не закончена.", model.status());
        assertEquals("Проверка 1 модуля не закончена.", model.shortStatus());
    }

    @Test
    public void nothingIsCalledFixedInAModuleTheUserDidNotChange()
    {
        FileIssues hidden = Samples.file(Samples.GOODS, LiveState.COMPLETE, 2, List.of());
        ViewInput input = Samples.input().withOpenFile(Samples.GOODS)
            .withSnapshot(Samples.snapshot(Samples.loaded(5), List.of(), List.of(Samples.orders(), hidden)))
            .withChanges(ChangeScope.of(Set.of(Samples.ORDER)));
        for (IssuesTab tab : List.of(IssuesTab.OPEN_MODULE, IssuesTab.WHOLE_PROJECT))
        {
            ViewModel model = presenter.present(input, ViewChoices.DEFAULT.withTab(tab));
            assertFalse(model.status(), model.status().contains("Исправлено"));
            assertFalse(model.shortStatus(), model.shortStatus().contains("Исправлено"));
        }
    }

    @Test
    public void aNarrowPanelWithNothingShortToSayShowsTheLongText()
    {
        ViewInput input = changed(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 0, List.of()),
            Samples.file(Samples.ORDER, LiveState.COMPLETE, 0, List.of()))
                .withScopeNote("Показаны замечания ветки main");
        for (IssuesTab tab : List.of(IssuesTab.OPEN_MODULE, IssuesTab.WHOLE_PROJECT))
        {
            ViewModel model = presenter.present(input, ViewChoices.DEFAULT.withTab(tab));
            assertEquals("Показаны замечания ветки main.", model.status());
            assertEquals("Показаны замечания ветки main.", model.shortStatus());
        }
    }

    @Test
    public void nothingFixedIsNotMentioned()
    {
        ViewModel model = mine(changed(Samples.order()));
        assertEquals("В изменённых модулях: 2 замечания.", model.status());
        assertEquals("В изменённых модулях: 2 замечания.", model.shortStatus());
    }

    @Test
    public void anIncompleteListIsNamedFirst()
    {
        assertTrue(statusOf(Completeness.TRUNCATED)
            .startsWith("Загружено 10000 из 14200: больше сервер не отдаёт. "));
        assertTrue(
            statusOf(Completeness.PARTIAL).startsWith("Список загружен не полностью, обновите его. "));
    }

    private String statusOf(Completeness completeness)
    {
        LayerStatus status = new LayerStatus("main", "1", "abc", completeness, Completeness.COMPLETE,
            false, 10000, 14200, Samples.LOADED);
        return mine(Samples.input()
            .withSnapshot(Samples.snapshot(status, List.of(), List.of(Samples.orders())))).status();
    }

    private static ViewInput changed(FileIssues... files)
    {
        List<FileIssues> all = new ArrayList<>(List.of(files));
        all.add(Samples.goods());
        return Samples.input().withChanges(ChangeScope.of(Set.of(Samples.ORDERS, Samples.ORDER)))
            .withSnapshot(Samples.snapshot(Samples.loaded(5), List.of(), all));
    }

    @Test
    public void outdatedRemovalsAreNotCalledFixed()
    {
        FileIssues broken = Samples.file(Samples.ORDER, LiveState.FAILED, LiveMode.COMPARED, true, 1, List.of());
        ViewModel alone = mine(changed(broken));
        assertEquals("Проверка 1 модуля не закончена.", alone.status());
        assertEquals("Проверка не закончена", alone.page().title());
        assertEquals(List.of("Проверено модулей: 0 из 1. Во всём проекте 5 замечаний.",
            "Возможно, в тексте модуля есть ошибки."), alone.page().lines());
        ViewModel both = mine(changed(broken, Samples.orders()));
        assertEquals("В изменённых модулях: 4 замечания, из них 2 новых. Исправлено с последнего анализа: 3. "
            + "Проверка 1 модуля не закончена.", both.status());
        assertEquals("В изменённых модулях: 4 замечания, из них 2 новых. Проверка 1 модуля не закончена.",
            both.shortStatus());
        assertTrue(both.statusHint(), both.statusHint().contains("могут измениться"));
    }

    @Test
    public void awaitedModulesAreNotCalledClean()
    {
        for (LiveState state : List.of(LiveState.PENDING, LiveState.STALE))
        {
            ViewModel model = mine(changed(Samples.file(Samples.ORDERS, state, 0, List.of()),
                Samples.file(Samples.ORDER, state, 0, List.of())));
            assertEquals("Проверка 2 модулей не закончена.", model.status());
            assertEquals("Проверяем ваши изменения", model.page().title());
        }
        FileIssues pending = Samples.file(Samples.ORDERS, LiveState.PENDING, 0, List.of());
        assertEquals("the live analysis stopped", "Проверка не закончена",
            mine(changed(pending).withLive(LiveStatus.failed(null))).page().title());
    }

    @Test
    public void modulesNotComparedWithTheServerAreNamed()
    {
        FileIssues lines =
            Samples.file(Samples.ORDERS, LiveState.COMPLETE, LiveMode.CHANGED_LINES, false, 0, List.of());
        FileIssues nothing =
            Samples.file(Samples.ORDER, LiveState.COMPLETE, LiveMode.NOT_COMPARABLE, false, 0, List.of());
        ViewModel empty = mine(changed(lines, nothing));
        String phrase = "Модули, которые не удалось сравнить с сервером: 2.";
        assertEquals(phrase, empty.status());
        assertEquals("Не сравнили модулей: 2.", empty.shortStatus());
        assertEquals("Проверить изменения полностью не удалось", empty.page().title());
        assertEquals(List.of(phrase + " Во всём проекте 5 замечаний."), empty.page().lines());
        assertTrue(empty.statusHint(), empty.statusHint().contains("только в изменённых строках"));
        assertTrue(empty.statusHint(), empty.statusHint().contains("только замечания с сервера"));
        assertNull(empty.banner());
        ViewModel some = mine(changed(Samples.orders(), nothing));
        assertNull(some.page());
        assertTrue(some.status(), some.status().endsWith("Модули, которые не удалось сравнить с сервером: 1."));
        PageModel module = presenter.present(changed(lines).withOpenFile(Samples.ORDERS),
            ViewChoices.DEFAULT.withTab(IssuesTab.OPEN_MODULE)).page();
        assertEquals("Проверить изменения полностью не удалось", module.title());
    }

    // Banners

    private static ViewInput liveOnly(ConnectionStatus connection)
    {
        FileIssues orders = Samples.file(Samples.ORDERS, LiveState.COMPLETE, LiveMode.STANDALONE, false, 0,
            Samples.orders().issues().subList(0, 2));
        return Samples.input().withConnection(connection)
            .withSnapshot(Samples.snapshot(LayerStatus.NOT_LOADED, List.of(), List.of(orders)));
    }

    @Test
    public void liveIssuesAreShownWhateverTheConnectionIs()
    {
        for (Kind kind : Kind.values())
        {
            ViewModel model = mine(liveOnly(new ConnectionStatus(kind, null, "trade-main", null)));
            assertNull(kind.toString(), model.page());
            assertEquals(2, model.list().shown());
            boolean silent =
                Set.of(Kind.CONNECTED, Kind.WITHOUT_SERVER, Kind.STARTING, Kind.SEARCHING).contains(kind);
            assertEquals(kind.toString(), silent, model.banner() == null);
        }
        ViewModel unreachable = mine(liveOnly(ConnectionStatus.failed(Kind.UNREACHABLE, null)));
        assertEquals("Показываем только замечания, найденные на лету.", unreachable.banner().text());
        assertEquals("Список не загружен", unreachable.header().state());
        assertEquals("a cached list stays as well", 6,
            mine(Samples.input().withConnection(ConnectionStatus.of(Kind.NOT_BOUND))).list().shown());
    }

    @Test
    public void aModuleIsNotCalledCleanWithoutTheListOfTheServer()
    {
        ViewInput input = liveOnly(ConnectionStatus.failed(Kind.UNREACHABLE, null)).withOpenFile(Samples.GOODS);
        assertEquals("Замечания ещё не загружены",
            presenter.present(input, ViewChoices.DEFAULT.withTab(IssuesTab.OPEN_MODULE)).page().title());
    }

    @Test
    public void anUnreachableServerLeavesTheListAndOffersARetry()
    {
        ViewModel model =
            mine(Samples.input().withConnection(ConnectionStatus.failed(Kind.UNREACHABLE, "Нет соединения")));
        assertNull(model.page());
        assertEquals("Сервер не отвечает.", model.banner().title());
        assertEquals("Нет соединения. Показываем замечания, загруженные в 17:12. "
            + "Изменённые модули проверяются на лету.", model.banner().text());
        assertEquals(List.of(UserCommand.RETRY_SERVER, UserCommand.SERVER_DETAILS), commands(model.banner().actions()));
        assertEquals("Список от 17:12", model.header().state());
        ViewModel denied = mine(Samples.input().withConnection(ConnectionStatus.failed(Kind.DENIED, null)));
        assertEquals(List.of(UserCommand.CONNECT, UserCommand.SERVER_DETAILS), commands(denied.banner().actions()));
    }

    @Test
    public void aFailedLiveAnalysisNamesTheReason()
    {
        BannerModel banner = mine(Samples.input().withLive(LiveStatus.failed("Не хватило памяти"))).banner();
        assertEquals("Проверка на лету не работает.", banner.title());
        assertEquals("Не хватило памяти. Показываем только замечания с сервера.", banner.text());
        assertEquals(List.of(UserCommand.RETRY_LIVE, UserCommand.LIVE_DETAILS), commands(banner.actions()));
    }

    @Test
    public void aFailureTheSettingsAreToBlameForLeadsThere()
    {
        LiveStatus live = new LiveStatus(LiveStatus.Kind.FAILED, "Не найден файл движка", true);
        List<UserCommand> expected =
            List.of(UserCommand.SETTINGS, UserCommand.RETRY_LIVE, UserCommand.LIVE_DETAILS);
        assertEquals(expected, commands(mine(Samples.input().withLive(live)).banner().actions()));
        PageModel page = mine(empty().withConnection(ConnectionStatus.WITHOUT_SERVER).withLive(live)).page();
        assertEquals(List.of("Не найден файл движка."), page.lines());
        assertEquals(expected, commands(page.actions()));
        assertEquals(ViewAction.Look.PRIMARY, page.actions().getFirst().look());
    }

    private static List<UserCommand> commands(List<ViewAction> actions)
    {
        return actions.stream().map(ViewAction::command).toList();
    }

    // Pages

    private static ViewInput empty()
    {
        return Samples.input().withSnapshot(null);
    }

    @Test
    public void theSetupIsExplainedStepByStep()
    {
        PageModel page = mine(empty().withConnection(ConnectionStatus.NOT_CONFIGURED)).page();
        assertEquals("Подключите проект \"Торговля\" к SonarQube", page.title());
        assertEquals("не указаны", page.steps().getFirst().value());
        assertEquals(List.of(UserCommand.CONNECT, UserCommand.WORK_WITHOUT_SERVER), commands(page.actions()));
        assertFalse(page.withHeader());
        assertEquals("Выберите проект", mine(ViewInput.of(null)).page().title());
    }

    @Test
    public void theProposedProjectHasToBeConfirmed()
    {
        PageModel page =
            mine(empty().withConnection(ConnectionStatus.proposed("https://sonar.example.com", "trade-main")))
                .page();
        assertEquals("Это ваш проект на сервере?", page.title());
        assertEquals("Для проекта \"Торговля\" нашёлся проект \"trade-main\".", page.lines().getFirst());
        assertEquals(List.of("Да", "Выбрать другой"), page.actions().stream().map(ViewAction::label).toList());
        assertEquals(List.of(UserCommand.CONFIRM_PROJECT, UserCommand.CHOOSE_SERVER_PROJECT),
            commands(page.actions()));
        assertEquals(List.of(UserCommand.CHOOSE_SERVER_PROJECT, UserCommand.WORK_WITHOUT_SERVER),
            commands(mine(empty().withConnection(ConnectionStatus.of(Kind.NOT_BOUND))).page().actions()));
        assertNotNull(mine(empty().withConnection(ConnectionStatus.of(Kind.SEARCHING))).page().progress());
    }

    @Test
    public void everyFullPageNamesTheProject()
    {
        for (Kind kind : Kind.values())
        {
            for (String problem : new String[] { null, "Нашлось несколько похожих проектов: А, Б" })
            {
                ConnectionStatus connection = new ConnectionStatus(kind, null, "trade", problem);
                PageModel page = mine(empty().withConnection(connection)).page();
                assertTrue(kind + ": " + page,
                    page == null || page.withHeader() || (page.title() + page.lines()).contains("\"Торговля\""));
            }
        }
        assertEquals("Выберите проект на сервере для \"Торговля\"",
            mine(empty().withConnection(ConnectionStatus.of(Kind.NOT_BOUND))).page().title());
    }

    @Test
    public void theFirstLoadingShowsItsProgress()
    {
        PageModel page = mine(empty().withProgress(new RefreshProgress(2100, 4560))).page();
        assertEquals("Загружаем замечания с сервера", page.title());
        assertEquals(List.of("2100 из 4560. Можно продолжать работу."), page.lines());
        assertEquals(List.of(UserCommand.CANCEL), commands(page.actions()));
        assertTrue(page.withHeader());
        assertFalse(page.withFilter());
    }

    @Test
    public void withoutAListTheNextStepIsOffered()
    {
        assertEquals(List.of(UserCommand.REFRESH), commands(mine(empty()).page().actions()));
        PageModel unreachable =
            mine(empty().withConnection(ConnectionStatus.failed(Kind.UNREACHABLE, "Нет соединения"))).page();
        assertEquals("Сервер не отвечает", unreachable.title());
        assertEquals("Нет соединения.", unreachable.lines().getFirst());
        assertEquals("Сервер не принял токен",
            mine(empty().withConnection(ConnectionStatus.failed(Kind.DENIED, null))).page().title());
    }

    @Test
    public void insteadOfAMissingProjectAnotherOneCanBeChosen()
    {
        ConnectionStatus connection = ConnectionStatus.failed(Kind.MISSING, "x");
        PageModel page = mine(empty().withConnection(connection)).page();
        assertEquals("Проект на сервере не найден", page.title());
        assertEquals(List.of(UserCommand.CHOOSE_SERVER_PROJECT, UserCommand.RETRY_SERVER, UserCommand.SERVER_DETAILS),
            commands(page.actions()));
        BannerModel banner = mine(Samples.input().withConnection(connection)).banner();
        assertEquals("Проект на сервере не найден.", banner.title());
        assertEquals(List.of(UserCommand.CHOOSE_SERVER_PROJECT, UserCommand.SERVER_DETAILS),
            commands(banner.actions()));
    }

    @Test
    public void aProjectWithoutAnAnalysisIsNotCalledClean()
    {
        ConnectionStatus connection = ConnectionStatus.failed(Kind.NOT_ANALYSED, "x");
        PageModel page = presenter.present(empty().withConnection(connection), WHOLE).page();
        assertEquals("Проект на сервере ещё не анализировался", page.title());
        assertEquals(List.of("Запустите его анализ в CI, затем нажмите \"Повторить\"."), page.lines());
        assertEquals(List.of(UserCommand.RETRY_SERVER, UserCommand.CHOOSE_SERVER_PROJECT, UserCommand.SERVER_DETAILS),
            commands(page.actions()));
        BannerModel banner = mine(Samples.input().withConnection(connection)).banner();
        assertEquals("Проект на сервере ещё не анализировался.", banner.title());
        assertEquals(List.of(UserCommand.RETRY_SERVER, UserCommand.SERVER_DETAILS), commands(banner.actions()));
    }

    @Test
    public void aMergeRequestAloneDoesNotMakeTheProjectClean()
    {
        ViewInput alone = Samples.input().withSnapshot(layers(LayerStatus.NOT_LOADED, Samples.loaded(0)));
        assertNotCleanProject(alone);
        assertNotCleanProject(alone.withConnection(ConnectionStatus.failed(Kind.NOT_ANALYSED, "x")));

        ViewInput both = Samples.input().withSnapshot(layers(Samples.loaded(0), Samples.loaded(0)));
        assertEquals("В проекте замечаний нет", presenter.present(both, WHOLE).page().title());
        assertEquals("Весь проект 0", presenter.present(both, WHOLE).tabs().getLast().label());
    }

    @Test
    public void anOutdatedEmptyListDoesNotMakeTheProjectClean()
    {
        LayerStatus old = new LayerStatus("main", "1", "abc", Completeness.COMPLETE, Completeness.COMPLETE, true, 0, 0,
            Samples.LOADED);
        ViewInput input = Samples.input().withSnapshot(layers(old, LayerStatus.NOT_LOADED));
        assertNotCleanProject(input.withConnection(ConnectionStatus.failed(Kind.UNREACHABLE, "x")));
        assertNotCleanProject(input.withConnection(ConnectionStatus.WITHOUT_SERVER));
        ViewInput changed = input.withConnection(ConnectionStatus.WITHOUT_SERVER).withLive(LiveStatus.DISABLED)
            .withChanges(ChangeScope.of(Set.of(Samples.ORDERS)));
        assertEquals("Проверка не закончена", mine(changed).page().title());
    }

    private static ProjectIssuesSnapshot layers(LayerStatus baseline, LayerStatus mergeRequest)
    {
        return new ProjectIssuesSnapshot(1, new TreeMap<>(), List.of(), baseline, mergeRequest);
    }

    private void assertNotCleanProject(ViewInput input)
    {
        ViewModel model = presenter.present(input, WHOLE);
        assertFalse(model.page().title(), model.page().title().endsWith("замечаний нет"));
        assertEquals("no zero either", "Весь проект", model.tabs().getLast().label());
        assertFalse(model.status(), model.status().contains("Во всём проекте"));
    }

    @Test
    public void theLiveAnalysisWithoutAServerHasItsOwnPages()
    {
        ViewInput alone = empty().withConnection(ConnectionStatus.WITHOUT_SERVER);
        PageModel preparing = mine(alone.withLive(LiveStatus.PREPARING)).page();
        assertEquals("Готовим проверку на лету", preparing.title());
        assertTrue(preparing.lines().getFirst(), preparing.lines().getFirst().contains("может занять минуту"));
        PageModel failed = mine(alone.withLive(LiveStatus.failed("Не найдена Java"))).page();
        assertEquals(List.of("Не найдена Java."), failed.lines());
        assertEquals(List.of(UserCommand.RETRY_LIVE, UserCommand.LIVE_DETAILS), commands(failed.actions()));
        PageModel disabled = mine(alone.withLive(LiveStatus.DISABLED)).page();
        assertEquals("Проверка на лету выключена", disabled.title());
        assertEquals(List.of(UserCommand.ENABLE_LIVE, UserCommand.CHECK_PROJECT, UserCommand.CONNECT),
            commands(disabled.actions()));
    }

    @Test
    public void cleanChangesSayWhatWasChecked()
    {
        PageModel page = mine(clean(LiveState.COMPLETE, Samples.loaded(5))).page();
        assertEquals("В ваших изменениях замечаний нет", page.title());
        assertEquals(List.of("Проверено модулей: 1. Во всём проекте 5 замечаний."), page.lines());
        assertEquals(List.of(UserCommand.SHOW_WHOLE_PROJECT), commands(page.actions()));
        assertTrue(page.withFilter());
    }

    @Test
    public void uncheckedChangesAreNotCalledClean()
    {
        PageModel pending = mine(clean(LiveState.PENDING, Samples.loaded(5))).page();
        assertEquals("Проверяем ваши изменения", pending.title());
        PageModel notLive = mine(clean(LiveState.NOT_ANALYSED, Samples.loaded(5)).withLive(LiveStatus.OFF)).page();
        assertEquals("На сервере замечаний к вашим изменениям нет", notLive.title());
        assertEquals("Последние правки ещё не проверены.", notLive.lines().getFirst());
        LayerStatus partial =
            new LayerStatus("main", "1", "abc", Completeness.PARTIAL, Completeness.COMPLETE,
                false, 5, 9, Samples.LOADED);
        assertTrue(mine(clean(LiveState.COMPLETE, partial)).page().lines().getLast().contains("неполный"));
    }

    @Test
    public void withoutLiveAnalysisAnEmptyListIsOnlyTheStateOfTheLastAnalysis()
    {
        ViewInput input = clean(LiveState.NOT_ANALYSED, Samples.loaded(5)).withLive(LiveStatus.DISABLED);
        for (IssuesTab tab : List.of(IssuesTab.MY_CHANGES, IssuesTab.OPEN_MODULE))
        {
            PageModel page =
                presenter.present(input.withOpenFile(Samples.ORDERS), ViewChoices.DEFAULT.withTab(tab)).page();
            assertTrue(page.title(), page.title().startsWith("На сервере замечаний к"));
            assertEquals("Так было при последнем анализе. Более поздние правки не проверяются: "
                + "проверка на лету выключена.", page.lines().getFirst());
            assertEquals(UserCommand.ENABLE_LIVE, page.actions().getFirst().command());
        }
        assertEquals("На сервере замечаний к изменённым модулям нет.", mine(input).status());
        assertEquals("С сервера в 17:12, проверка на лету выключена", mine(input).header().state());
        PageModel whole = presenter.present(
            input.withSnapshot(Samples.snapshot(Samples.loaded(0), List.of(), List.of())), WHOLE).page();
        assertEquals("На сервере замечаний к проекту нет", whole.title());
    }

    @Test
    public void modulesLeftOutOfTheLiveAnalysisAreNotCalledClean()
    {
        ViewModel model = mine(clean(LiveState.COMPLETE, Samples.loaded(5)).withLive(
            new LiveStatus(LiveStatus.Kind.READY, "Проверяем на лету первые 200 изменённых модулей из 350")));
        assertEquals("На сервере замечаний к вашим изменениям нет", model.page().title());
        assertEquals("Проверяем на лету первые 200 изменённых модулей из 350.", model.page().lines().getFirst());
        assertTrue(model.status(), model.status().endsWith("из 350."));
        assertFalse(model.shortStatus(), model.shortStatus().contains("350"));
    }

    @Test
    public void aDeletedModuleNeedsNoCheck()
    {
        assertEquals("В ваших изменениях замечаний нет",
            mine(clean(LiveState.NOT_ANALYSED, Samples.loaded(5))).page().title());
    }

    @Test
    public void theCheckOfTheWholeProjectTakesThePlaceOfTheServer()
    {
        ViewInput alone = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER);
        ViewModel model = mine(alone);
        assertEquals("Проверено здесь в 17:12, изменённые модули проверяются на лету", model.header().state());
        MergedIssue found = Samples.order().issues().getFirst();
        assertEquals("проверено", presenter.row(found, alone).originName());
        assertEquals("Блокирующее, строка 64, найдено при проверке проекта.",
            presenter.details(found, alone).facts());
        ViewModel running = mine(alone.withProgress(new RefreshProgress(0, 0)));
        assertEquals("Проверяем весь проект", running.header().state());
        assertTrue(running.header().refreshing());
        assertEquals("Отменить", running.header().action());
        assertEquals("Проверить весь проект", mine(alone).header().action());
        assertEquals("Обновить", mine(Samples.input()).header().action());

        ViewInput unchecked = alone.withSnapshot(Samples.snapshot(LayerStatus.NOT_LOADED, List.of(),
            List.of(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 0, List.of()))));
        PageModel page = presenter.present(unchecked, WHOLE).page();
        assertEquals("Весь проект ещё не проверялся", page.title());
        assertEquals(List.of(UserCommand.CHECK_PROJECT, UserCommand.CONNECT), commands(page.actions()));
        PageModel progress = mine(empty().withConnection(ConnectionStatus.WITHOUT_SERVER)
            .withProgress(new RefreshProgress(0, 0))).page();
        assertEquals(List.of(UserCommand.CANCEL), commands(progress.actions()));

        BannerModel failed =
            mine(alone.withConnection(ConnectionStatus.failed(Kind.WITHOUT_SERVER, "Не хватило памяти"))).banner();
        assertEquals("Не хватило памяти.", failed.text());
        assertEquals(List.of(UserCommand.CHECK_PROJECT, UserCommand.SERVER_DETAILS), commands(failed.actions()));
    }

    private static ViewInput checking(ViewInput input, int done, CheckStage stage)
    {
        return input.withConnection(ConnectionStatus.WITHOUT_SERVER)
            .withProgress(new RefreshProgress(done, stage == CheckStage.LISTING ? 0 : 2184, false, null, null, stage));
    }

    private void assertProgress(String full, String brief, int done, CheckStage stage)
    {
        ViewModel repeated = mine(checking(Samples.input(), done, stage));
        assertNull("the earlier list stays", repeated.page());
        assertEquals(full, repeated.header().state());
        assertEquals(brief, repeated.header().shortState());
        assertTrue(repeated.header().stateHint(), repeated.header().stateHint().startsWith(full));
        PageModel page = mine(checking(empty(), done, stage)).page();
        assertEquals("Проверяем весь проект", page.title());
        assertEquals(List.of(full + ". Можно продолжать работу."), page.lines());
        assertEquals(stage == CheckStage.LISTING ? 0 : 2184, page.progress().total());
        assertEquals(List.of(UserCommand.CANCEL), commands(page.actions()));
    }

    @Test
    public void aCheckTellsHowFarItIs()
    {
        String checked = "Проверено 665 из 2184 модулей";
        String brief = "665 из 2184";
        assertProgress(checked, brief, 665, CheckStage.analyzing(CheckStage.UNKNOWN));
        assertProgress(checked + ", осталось около минуты", brief, 665, CheckStage.analyzing(1));
        assertProgress(checked + ", осталось около 5 минут", brief, 665, CheckStage.analyzing(5));
        assertProgress(checked + ", осталось больше часа", brief, 665, CheckStage.analyzing(CheckStage.OVER_AN_HOUR));
        assertProgress("Проверяем последние модули, готово 2180 из 2184", "2180 из 2184", 2180,
            CheckStage.LAST_FILES);
        assertProgress("Строим список замечаний", "Строим список", 0, CheckStage.LISTING);
    }

    @Test
    public void aCheckWithoutNumbersIsOnlyAnnounced()
    {
        ViewInput silent = empty().withConnection(ConnectionStatus.WITHOUT_SERVER)
            .withProgress(new RefreshProgress(0, 0));
        assertEquals("Проверяем весь проект", mine(silent).header().state());
        assertEquals("Проверяем весь проект", mine(silent).header().shortState());
        assertEquals(1, mine(silent).page().lines().size());
        assertTrue(mine(silent).page().lines().getFirst().startsWith("Сначала движок читает метаданные"));
    }

    /** The cross that cancels a check must not move away from under the mouse, whatever the check says. */
    @Test
    public void theButtonsOfTheHeaderStayThroughoutACheck()
    {
        ViewInput alone = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER);
        List<HeaderModel> headers = new ArrayList<>();
        for (RefreshProgress progress : List.of(new RefreshProgress(0, 0),
            RefreshProgress.preparing("Загружаем движок: 40 МБ из 170"), RefreshProgress.STOPPING))
        {
            headers.add(mine(alone.withProgress(progress)).header());
        }
        for (int done : new int[] { 0, 37, 415, 1445, 2184 })
        {
            headers.add(mine(checking(alone, done, CheckStage.analyzing(CheckStage.UNKNOWN))).header());
            headers.add(mine(checking(alone, done, CheckStage.analyzing(5))).header());
            headers.add(mine(checking(alone, done, CheckStage.LAST_FILES)).header());
        }
        headers.add(mine(checking(alone, 0, CheckStage.LISTING)).header());
        // The loading from a server is a run as well.
        headers.add(mine(Samples.input().withProgress(new RefreshProgress(0, 0))).header());
        headers.add(mine(Samples.input().withProgress(new RefreshProgress(10_000, 10_000))).header());
        headers.add(loading(4560, ScopeOption.branch("b", "release")));
        headers.add(loading(4560, ScopeOption.mergeRequest("r", "113", "113")));

        ToIntFunction<String> measure = text -> 7 * text.length();
        int widest = HeaderPlan.widestRunningState(measure);
        for (HeaderModel header : headers)
        {
            assertTrue(header.shortState(), measure.applyAsInt(header.shortState()) <= widest);
        }
        for (int width = 150; width <= 1400; width += 5)
        {
            Set<List<Object>> places = new HashSet<>();
            for (HeaderModel header : headers)
            {
                HeaderPlan plan = HeaderPlan.running(width, new HeaderPlan.Needs(100, 0,
                    measure.applyAsInt(header.state()), measure.applyAsInt(header.shortState()), 23, 200, 70), widest);
                places.add(List.of(plan.buttonsAsIcons(), plan.project(), plan.scope()));
            }
            assertEquals(width + ": " + places, 1, places.size());
        }
    }

    @Test
    public void aNewProgressGivesTheSameViewAsANewStart()
    {
        for (ViewInput input : List.of(Samples.input(), empty()))
        {
            ViewModel first = mine(checking(input, 665, CheckStage.analyzing(1)));
            ViewInput later = checking(input, 2180, CheckStage.LAST_FILES);
            assertEquals(mine(later), presenter.withProgress(first, later));
        }
    }

    private PageModel module(ViewInput input)
    {
        return presenter.present(input, ViewChoices.DEFAULT.withTab(IssuesTab.OPEN_MODULE)).page();
    }

    /** Nobody works with a server; the open module has no issues and was not changed. */
    private static ViewInput unchanged(LayerStatus check, FileIssues... files)
    {
        List<FileIssues> all = new ArrayList<>(List.of(files));
        all.add(Samples.orders());
        return Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER).withOpenFile(Samples.GOODS)
            .withSnapshot(Samples.snapshot(check, List.of(), all));
    }

    @Test
    public void aModuleNobodyCheckedIsNotCalledClean()
    {
        PageModel page = module(unchanged(LayerStatus.NOT_LOADED));
        assertEquals("Этот модуль не проверен", page.title());
        assertEquals(UserCommand.CHECK_PROJECT, page.actions().getFirst().command());

        PageModel off = module(unchanged(LayerStatus.NOT_LOADED).withLive(LiveStatus.DISABLED));
        assertEquals("Этот модуль не проверен", off.title());
        assertEquals("На лету модуль не проверяется: проверка на лету выключена.", off.lines().getFirst());
        assertEquals(List.of(UserCommand.CHECK_PROJECT, UserCommand.ENABLE_LIVE),
            commands(off.actions()).subList(0, 2));

        FileIssues pending =
            Samples.file(Samples.GOODS, LiveState.PENDING, LiveMode.STANDALONE, false, 0, List.of());
        assertEquals("Проверяем этот модуль", module(unchanged(LayerStatus.NOT_LOADED, pending)).title());
    }

    @Test
    public void aModuleIsCleanAfterACoveringCheckOrALiveResult()
    {
        assertEquals("В этом модуле замечаний нет", module(unchanged(Samples.loaded(4))).title());
        FileIssues checked =
            Samples.file(Samples.GOODS, LiveState.COMPLETE, LiveMode.STANDALONE, false, 0, List.of());
        assertEquals("В этом модуле замечаний нет",
            module(unchanged(LayerStatus.NOT_LOADED, checked)).title());

        ViewInput uncovered = unchanged(Samples.loaded(4)).withUncovered(Set.of(Samples.GOODS));
        assertEquals("Этот модуль не проверен", module(uncovered).title());
        assertEquals("Последняя проверка проекта его не охватила.", module(uncovered).lines().getFirst());
        assertEquals("В этом модуле замечаний нет",
            module(unchanged(Samples.loaded(4), checked).withUncovered(Set.of(Samples.GOODS))).title());

        LayerStatus limited = new LayerStatus("check", "1", null, Completeness.PARTIAL, Completeness.COMPLETE, false,
            4, 4, Samples.LOADED);
        assertEquals("Этот модуль не проверен", module(unchanged(limited)).title());
    }

    /** A check that found more critical, major and other issues than fit. */
    private static LayerStatus cut(Completeness completeness, Map<SonarSeverity, Integer> leftOut)
    {
        return new LayerStatus("check", "1", null, completeness, Completeness.COMPLETE, false, 50_000, 72_203,
            Samples.LOADED, leftOut);
    }

    @Test
    public void aListWithTheMostSevereIssuesTellsHowManyThereAre()
    {
        LayerStatus check = cut(Completeness.TRUNCATED, Map.of(SonarSeverity.MAJOR, 3, SonarSeverity.INFO, 22_200));
        ViewModel model = presenter.present(unchanged(check), WHOLE);
        String sentence = "Показаны самые важные замечания: 50\u00a0000 из 72\u00a0203.";
        assertTrue(model.status(), model.status().startsWith(sentence));
        assertEquals(List.of("0", "1", "2+", "1+"), model.chips().stream().map(ChipModel::number).toList());
        assertEquals("Скрыть: Важные 2+\nВ списке могут быть не все замечания этой критичности.",
            model.chips().get(2).hint());
        assertEquals("Скрыть: Критичные 1", model.chips().get(1).hint());
        assertEquals(List.of("Открытый модуль 0+", "Мои изменения 4+", "Весь проект 4+"),
            model.tabs().stream().map(TabModel::label).toList());

        assertTrue(presenter.present(unchanged(cut(Completeness.PARTIAL, check.leftOut())), WHOLE).status()
            .startsWith("Проверка была ограничена: в настройках проекта заданы подсистемы или базовая ветка. "
                + sentence));
    }

    /** Live checks leave out some rules, so their silence does not prove that the check found nothing. */
    @Test
    public void aLiveCheckDoesNotMakeUpForWhatWasLeftOut()
    {
        LayerStatus check = cut(Completeness.TRUNCATED, Map.of(SonarSeverity.MAJOR, 22_203));
        ViewModel some = mine(unchanged(check).withChanges(ChangeScope.of(Set.of(Samples.ORDERS))));
        assertEquals(List.of("0", "1", "2+", "1"), some.chips().stream().map(ChipModel::number).toList());

        FileIssues clean =
            Samples.file(Samples.GOODS, LiveState.COMPLETE, LiveMode.STANDALONE, false, 0, List.of());
        ViewInput input = unchanged(check, clean);
        assertEquals("В списке проверки замечаний здесь нет", module(input).title());
        for (ViewInput changed : List.of(input.withChanges(ChangeScope.of(Set.of(Samples.GOODS))),
            input.withEditedOnly(Set.of(Samples.GOODS), ChangesProblem.NO_GIT)))
        {
            ViewModel model = mine(changed);
            assertEquals("В списке проверки замечаний здесь нет", model.page().title());
            assertEquals("Мои изменения 0+", model.tabs().get(1).label());
            assertFalse(model.status(), model.status().contains("замечаний нет"));
        }
        assertEquals("nothing is changed", "Мои изменения 0",
            mine(input.withChanges(ChangeScope.of(Set.of()))).tabs().get(1).label());
    }

    @Test
    public void aModuleTheListOfTheCheckLacksIsNotCalledClean()
    {
        ViewInput input = unchanged(cut(Completeness.TRUNCATED, Map.of(SonarSeverity.INFO, 22_203)));
        PageModel page = module(input);
        assertEquals("В списке проверки замечаний здесь нет", page.title());
        assertEquals(List.of("Показаны самые важные замечания: 50\u00a0000 из 72\u00a0203."), page.lines());
        ViewInput changed = input.withChanges(ChangeScope.of(Set.of(Samples.GOODS)))
            .withLive(LiveStatus.DISABLED);
        assertEquals("В списке проверки замечаний здесь нет", module(changed).title());
    }

    @Test
    public void anIncompleteListOfTheServerProvesNothingForAModule()
    {
        LayerStatus truncated = new LayerStatus("main", "1", "abc", Completeness.TRUNCATED, Completeness.COMPLETE,
            false, 10_000, 20_000, Samples.LOADED);
        ViewInput input = Samples.input().withOpenFile("src/CommonModules/Склад/Module.bsl")
            .withSnapshot(Samples.snapshot(truncated, List.of(), List.of(Samples.orders())));
        assertEquals("В загруженном списке замечаний к этому модулю нет", module(input).title());
    }

    @Test
    public void theProjectIsNotCleanWithModulesTheCheckMissed()
    {
        ViewInput input = Samples.input().withConnection(ConnectionStatus.WITHOUT_SERVER)
            .withSnapshot(Samples.snapshot(Samples.loaded(0), List.of(), List.of()))
            .withUncovered(Set.of(Samples.GOODS));
        PageModel page = presenter.present(input, WHOLE).page();
        assertEquals("Проект проверен не полностью", page.title());
        assertEquals(List.of("Модули, которые изменились после начала проверки и ещё не проверены: 1."), page.lines());
        ViewInput live = input.withSnapshot(Samples.snapshot(Samples.loaded(0), List.of(), List.of(
            Samples.file(Samples.GOODS, LiveState.COMPLETE, 0, List.of()))));
        assertEquals("checked live instead", "В проекте замечаний нет",
            presenter.present(live, WHOLE).page().title());
    }

    @Test
    public void aMessageOfTheHostAndANoteAboutTheBranchAreShown()
    {
        BannerModel notice = new BannerModel("Анализ ветки.", "Идёт", List.of());
        ViewModel model =
            mine(Samples.input().withNotice(notice).withScopeNote("Показаны замечания ветки main"));
        assertEquals(notice, model.banner());
        assertTrue(model.status(), model.status().endsWith("Показаны замечания ветки main."));
        assertTrue(model.header().stateHint(), model.header().stateHint().contains("ветки main."));
        assertEquals("Merge request 147: Остатки по складам\nПоказаны замечания ветки main.",
            model.header().scopeHint());
        assertEquals("Merge request 147: Остатки по складам", mine(Samples.input()).header().scopeHint());
    }

    private static ViewInput clean(LiveState live, LayerStatus status)
    {
        return Samples.input().withChanges(ChangeScope.of(Set.of(Samples.ORDERS)))
            .withSnapshot(Samples.snapshot(status, List.of(),
                List.of(Samples.file(Samples.ORDERS, live, 0, List.of()), Samples.goods())));
    }

    @Test
    public void unknownChangesNameTheReasonAndOfferTheWholeProject()
    {
        for (ChangesProblem problem : ChangesProblem.values())
        {
            ViewModel model = mine(Samples.input().withUnknownChanges(problem));
            assertFalse(model.page().lines().getFirst().isEmpty());
            assertEquals(List.of(UserCommand.SHOW_WHOLE_PROJECT), commands(model.page().actions()));
            assertEquals("Мои изменения", model.tabs().get(1).label());
        }
        assertEquals("Проекта нет в git, сравнить модули не с чем. Здесь появятся модули, которые вы измените.",
            mine(Samples.input().withUnknownChanges(ChangesProblem.NO_GIT)).page().lines().getFirst());
        assertEquals("Вы пока ничего не изменили",
            mine(Samples.input().withChanges(ChangeScope.of(Set.of()))).page().title());
    }

    @Test
    public void emptyTabsSayWhy()
    {
        ViewChoices module = ViewChoices.DEFAULT.withTab(IssuesTab.OPEN_MODULE);
        assertEquals("Откройте модуль",
            presenter.present(Samples.input().withOpenFile(null), module).page().title());
        assertEquals("В этом модуле замечаний нет",
            presenter.present(Samples.input().withOpenFile("src/CommonModules/Склад/Module.bsl"), module).page()
                .title());
        assertEquals("В проекте замечаний нет", presenter.present(
            Samples.input().withSnapshot(Samples.snapshot(Samples.loaded(0), List.of(), List.of())), WHOLE).page()
            .title());
        PageModel filtered =
            presenter.present(Samples.input(), ViewChoices.DEFAULT.withSearch("нет такого")).page();
        assertEquals("Фильтр скрывает 6 замечаний.", filtered.lines().getFirst());
        assertEquals(List.of(UserCommand.CLEAR_FILTER), commands(filtered.actions()));
    }

    // Lists

    @Test
    public void equalIssuesOfTwoModulesAreFoundInTheirOwnModules()
    {
        List<MergedIssue> twins = Samples.twins();
        ViewInput input = changed(Samples.file(Samples.ORDERS, LiveState.COMPLETE, 0, twins.subList(0, 1)),
            Samples.file(Samples.ORDER, LiveState.COMPLETE, 0, twins.subList(1, 2)));
        IssueList list = mine(input).list();
        for (MergedIssue twin : twins)
        {
            assertEquals(twin, list.at(list.find(IssueKey.of(twin)).orElseThrow()));
        }
    }

    @Test
    public void aVanishedIssueIsReplacedByItsNeighbour()
    {
        IssueList list = mine(Samples.input()).list();
        MergedIssue third = list.groups().getFirst().issues().get(2);
        assertEquals(new IssueList.Position(0, 2), list.find(IssueKey.of(third)).orElseThrow());
        assertEquals(new IssueList.Position(1, 1),
            list.nearest(new IssueList.Position(1, 5)).orElseThrow());
        assertEquals(new IssueList.Position(1, 1),
            list.nearest(new IssueList.Position(7, 0)).orElseThrow());
        assertTrue(IssueList.EMPTY.nearest(new IssueList.Position(0, 0)).isEmpty());
    }

    @Test
    public void aMessageOfSeveralLinesIsOneRow()
    {
        MergedIssue issue = Samples.issue(Samples.ORDERS, SonarSeverity.MAJOR, "Первая\n  вторая", 3, "Rule",
            IssueOrigin.SERVER, IssuePlace.LINE, Novelty.KNOWN, false);
        assertEquals("Первая вторая", row(issue).message());
    }

    @Test
    public void tenThousandIssuesAreFilteredWithoutAPause()
    {
        checkFilter(Samples.large(10_000), "замечание 7");
    }

    @Test
    public void tenThousandModulesAreFilteredWithoutAPause()
    {
        checkFilter(Samples.large(10_000, 1), "модуля 7");
    }

    private void checkFilter(ProjectIssuesSnapshot large, String search)
    {
        ViewInput input = Samples.input().withSnapshot(large);
        for (Grouping grouping : Grouping.values())
        {
            ViewChoices choices = WHOLE.withGrouping(grouping).withSearch(search);
            presenter.present(input, choices);
            long start = System.nanoTime();
            ViewModel model = presenter.present(input, choices);
            Duration spent = Duration.ofNanos(System.nanoTime() - start);
            assertTrue(model.list().shown() >= 1000);
            assertTrue(grouping + " took " + spent, spent.compareTo(FILTER_BOUND) < 0);
        }
    }
}
