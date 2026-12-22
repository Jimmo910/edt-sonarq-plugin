/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.IssueFacet;
import ru.jimmo.edt.sonarq.core.model.IssueSearch;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.model.ProfileInfo;

/** Tests for {@link SonarDataClient}: the requests it sends and the refusals it does not hide. */
public class SonarDataClientTest
{
    private static final AnalysedScope BRANCH = AnalysedScope.ofBranch("trade", "feature/x");

    private static final AnalysedScope REQUEST = AnalysedScope.ofMergeRequest("trade", "17");

    private static final String NO_ISSUES = "{\"paging\":{\"total\":0},\"issues\":[]}";

    private static final String REQUESTS = """
        {"pullRequests":[
          {"key":"17","title":"Add orders","branch":"feature/x","base":"main","target":"develop",
           "analysisDate":"2026-01-02T03:04:05+0000","url":"https://git.example.org/trade/17"},
          {"key":"18","branch":"feature/y","isOrphan":true}]}""";

    private StubSonarServer server;

    private SonarHttpClient http;

    private SonarDataClient client;

    @Before
    public void setUp() throws IOException
    {
        server = new StubSonarServer();
        http = new SonarHttpClient(SonarConnection.of(server.url(), "secret-token", 10));
        client = new SonarDataClient(http);
    }

    @After
    public void tearDown()
    {
        http.close();
        server.close();
    }

    private String lastRequest()
    {
        return server.requests().get(server.requests().size() - 1);
    }

    private static IssueSearch search(AnalysedScope scope)
    {
        return new IssueSearch(scope, Map.of(), null);
    }

    private static void assertFails(FailureKind kind, org.junit.function.ThrowingRunnable call)
    {
        assertEquals(kind, assertThrows(SonarServerException.class, call).getKind());
    }

    @Test
    public void newServersGetTheRenamedParameters() throws Exception
    {
        server.respond("/api/server/version", 200, "2026.3.0.1");
        server.respond("/api/issues/search", 200, NO_ISSUES);
        client.issues(search(BRANCH), 2);
        String request = lastRequest();
        assertTrue(request, request.contains("&components=trade&branch=feature%2Fx"));
        assertTrue(request, request.contains("resolved=false"));
        assertTrue(request, request.contains("&ps=500&p=2"));
        client.issues(search(REQUEST), 1);
        assertTrue(lastRequest(), lastRequest().contains("&components=trade&pullRequest=17"));
        assertFalse(lastRequest(), lastRequest().contains("branch="));
        assertEquals("the version is asked once", 3, server.requests().size());
    }

    @Test
    public void oldServersGetTheOldParameters() throws Exception
    {
        server.respond("/api/server/version", 200, "9.9.4.87374");
        server.respond("/api/issues/search", 200, NO_ISSUES);
        server.respond("/api/hotspots/search", 200, "{\"paging\":{\"total\":0},\"hotspots\":[]}");
        client.issues(search(AnalysedScope.ofBranch("trade", null)), 1);
        assertTrue(lastRequest(), lastRequest().endsWith("&componentKeys=trade"));
        client.hotspots(BRANCH, 1);
        assertTrue(lastRequest(), lastRequest().contains("status=TO_REVIEW"));
        assertTrue(lastRequest(), lastRequest().contains("&projectKey=trade&branch=feature%2Fx"));
    }

    @Test
    public void theParametersWereRenamedIn102()
    {
        assertFalse(SonarDataClient.isAtLeast102("9.9.4"));
        assertFalse(SonarDataClient.isAtLeast102("10.1.0"));
        assertTrue(SonarDataClient.isAtLeast102("10.2"));
        assertTrue(SonarDataClient.isAtLeast102("25.1.0.102122"));
        assertTrue(SonarDataClient.isAtLeast102("2026.3"));
    }

    @Test
    public void filtersAndFacetAreSent() throws Exception
    {
        server.respond("/api/server/version", 200, "10.4");
        server.respond("/api/issues/search", 200, NO_ISSUES);
        IssueSearch all = new IssueSearch(BRANCH, Map.of(), IssueFacet.SEVERITY);
        client.issues(all.narrow("MAJOR"), 1);
        assertTrue(lastRequest(), lastRequest().endsWith("&severities=MAJOR&facets=types"));
        client.issues(all.narrow("MAJOR").narrow("BUG").narrow("bsl:Typo"), 1);
        assertTrue(lastRequest(),
            lastRequest().endsWith("&severities=MAJOR&types=BUG&rules=bsl%3ATypo&facets=directories"));
    }

    @Test
    public void readsMergeRequests() throws Exception
    {
        server.respond("/api/project_pull_requests/list", 200, REQUESTS);
        List<MergeRequestInfo> requests = client.mergeRequests("trade");
        assertEquals(new MergeRequestInfo("17", "Add orders", "feature/x", "main", "develop",
            "2026-01-02T03:04:05+0000", "https://git.example.org/trade/17"), requests.get(0));
        assertEquals(new MergeRequestInfo("18", "", "feature/y", "", "", "", ""), requests.get(1));
    }

    @Test
    public void refusalsAreNotEmptyAnswers()
    {
        server.respond("/api/project_pull_requests/list", 404, "{}");
        server.respond("/api/project_branches/list", 403, "{}");
        server.respond("/api/navigation/global", 401, "{}");
        assertFails(FailureKind.NOT_FOUND, () -> client.mergeRequests("trade"));
        assertFails(FailureKind.FORBIDDEN, () -> client.branches("trade"));
        assertFails(FailureKind.UNAUTHORIZED, () -> client.edition());
    }

    @Test
    public void theLastAnalysisOfABranchHasARevision() throws Exception
    {
        server.respond("/api/project_analyses/search", 200, """
            {"paging":{"total":2},"analyses":[
              {"key":"A2","date":"2026-01-02","revision":"abc"},{"key":"A1","date":"2026-01-01"}]}""");
        assertEquals(new AnalysisStamp("A2", "2026-01-02", "abc"), client.lastAnalysis(BRANCH));
        assertTrue(lastRequest(), lastRequest().contains("project=trade&branch=feature%2Fx"));
    }

    @Test
    public void aBranchWithoutAnalysesHasNoStamp() throws Exception
    {
        server.respond("/api/project_analyses/search", 200, "{\"analyses\":[]}");
        assertEquals(AnalysisStamp.UNKNOWN, client.lastAnalysis(BRANCH));
    }

    @Test
    public void theLastAnalysisOfAMergeRequestComesFromItsList() throws Exception
    {
        server.respond("/api/project_pull_requests/list", 200, REQUESTS);
        assertEquals(new AnalysisStamp("", "2026-01-02T03:04:05+0000", null), client.lastAnalysis(REQUEST));
        assertFails(FailureKind.NOT_FOUND,
            () -> client.lastAnalysis(AnalysedScope.ofMergeRequest("trade", "99")));
    }

    @Test
    public void readsTheSourceButNotALoginPage() throws Exception
    {
        server.on("/api/sources/raw", exchange ->
        {
            boolean page = exchange.getRequestURI().getQuery().contains("Login");
            exchange.getResponseHeaders().set("Content-Type",
                page ? "text/html;charset=utf-8" : "text/plain;charset=utf-8");
            StubSonarServer.answer(exchange, 200, page ? "<html></html>" : "Процедура А()\n");
        });
        assertEquals("Процедура А()\n", client.source(REQUEST, "src/Общий/Module.bsl"));
        assertTrue(lastRequest(), lastRequest().contains("key=trade%3Asrc%2F"));
        assertTrue(lastRequest(), lastRequest().endsWith("&pullRequest=17"));
        assertFails(FailureKind.NOT_SONARQUBE, () -> client.source(REQUEST, "Login"));
    }

    @Test
    public void tellsWhetherAScopeExists() throws Exception
    {
        server.on("/api/components/show", exchange -> StubSonarServer.answer(exchange,
            exchange.getRequestURI().getQuery().contains("pullRequest") ? 404 : 200,
            "{\"component\":{\"key\":\"trade\"}}"));
        assertTrue(client.exists(BRANCH));
        assertFalse(client.exists(REQUEST));
    }

    @Test
    public void readsTheProfileAndItsRules() throws Exception
    {
        server.respond("/api/qualityprofiles/search", 200, """
            {"profiles":[{"key":"P1","name":"Trade way","language":"bsl",
              "rulesUpdatedAt":"2026-01-01T00:00:00+0000"}]}""");
        server.respond("/api/rules/search", 200, "{\"total\":7,\"p\":1,\"ps\":500,\"rules\":[{},{}],\"actives\":{}}");
        assertEquals(Optional.of(new ProfileInfo("P1", "Trade way", "2026-01-01T00:00:00+0000")),
            client.bslProfile("trade"));
        assertTrue(lastRequest(), lastRequest().endsWith("language=bsl&project=trade"));
        assertEquals(7, client.activeRules("P1", 1).total());
        assertEquals(2, client.activeRules("P1", 1).rules());
        assertTrue(lastRequest(), lastRequest().contains("activation=true&f=actives,params,severity,name"));
        assertTrue(lastRequest(), lastRequest().endsWith("&qprofile=P1"));
    }

    @Test
    public void aProjectMayHaveNoBslProfile() throws Exception
    {
        server.respond("/api/qualityprofiles/search", 200, "{\"profiles\":[]}");
        assertEquals(Optional.empty(), client.bslProfile("trade"));
    }
}
