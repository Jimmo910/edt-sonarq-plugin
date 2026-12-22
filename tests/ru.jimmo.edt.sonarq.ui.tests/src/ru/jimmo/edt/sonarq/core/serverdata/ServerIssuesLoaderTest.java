/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.GZIPInputStream;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.state.Acceptance;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.IssueMapping;
import ru.jimmo.edt.sonarq.core.state.Layer;
import ru.jimmo.edt.sonarq.core.state.ProjectIssues;

/** Tests for {@link ServerIssuesLoader} and the layers it makes. */
public class ServerIssuesLoaderTest
{
    private static final MergeRequestInfo REQUEST =
        new MergeRequestInfo("17", "Orders", "feature/x", "main", "main", "2026-01-02", "");

    private static final ServerScope BRANCH_ONLY = scope(null);

    private static final ServerScope WITH_REQUEST = scope(REQUEST);

    private static final String ANALYSES = "/api/project_analyses/search";

    private StubProject project;

    private Path folder;

    private ServerDataCache cache;

    private ServerIssuesLoader loader;

    private static ServerScope scope(MergeRequestInfo request)
    {
        return new ServerScope(StubProject.KEY, "main", true, request, ServerScope.Reason.MERGE_REQUEST_TARGET,
            "main", false);
    }

    @Before
    public void setUp() throws IOException
    {
        project = new StubProject();
        folder = Files.createTempDirectory("sonarq-loader-test");
        cache = new ServerDataCache(folder, project.server.url());
        loader = new ServerIssuesLoader(project.client, cache);
    }

    @After
    public void tearDown()
    {
        project.close();
        TempDirectories.delete(folder);
    }

    private void answerRequests(String body)
    {
        project.server.respond("/api/project_pull_requests/list", 200, body);
    }

    private LoadedIssues load(ServerScope scope) throws SonarServerException
    {
        return loader.load(scope, new NullProgressMonitor());
    }

    @Test
    public void loadsBothLayersForTheStore() throws Exception
    {
        project.add(700, "MAJOR", "BUG", "bsl:A", "conf/src");
        answerRequests("{\"pullRequests\":[{\"key\":\"17\",\"analysisDate\":\"2026-01-02\"}]}");
        LoadedIssues loaded = load(WITH_REQUEST);

        LoadedLayer baseline = loaded.baseline();
        assertEquals("main", baseline.issues().source());
        assertEquals(StubProject.REVISION, baseline.issues().revision());
        assertEquals("A1", baseline.issues().analysisId());
        assertEquals(Completeness.COMPLETE, baseline.issues().completeness());
        LoadedLayer request = loaded.mergeRequestLayer().orElseThrow();
        assertEquals("17", request.issues().source());
        assertNull("the server does not tell the revision of a merge request", request.issues().revision());
        assertEquals("2026-01-02", request.analysis().date());
        assertNotNull("but it has an identity", request.issues().analysisId());

        ProjectIssues store = new ProjectIssues(Runnable::run);
        store.bind(new IssueMapping(StubProject.KEY, "conf"));
        assertEquals(Acceptance.ACCEPTED, store.acceptRefresh(store.startRefresh(Layer.BASELINE), baseline.issues()));
        assertEquals(Acceptance.ACCEPTED,
            store.acceptRefresh(store.startRefresh(Layer.MERGE_REQUEST), request.issues()));
    }

    @Test
    public void hotspotsAreAmongTheIssues() throws Exception
    {
        project.add(2, "MAJOR", "BUG", "bsl:A", "src/A");
        project.hotspots = 1_203;
        LoadedLayer layer = load(BRANCH_ONLY).baseline();
        assertEquals(Completeness.COMPLETE, layer.issues().hotspots());
        assertEquals(1_205, layer.issues().issues().size());
        assertEquals(1_205, layer.issues().serverTotal());
        assertEquals(SonarIssueType.SECURITY_HOTSPOT, layer.issues().issues().get(2).type());
        assertEquals(SonarSeverity.MINOR, layer.issues().issues().get(2).severity());
        assertEquals(Completeness.COMPLETE, layer.issues().completeness());
    }

    @Test
    public void refusedHotspotsAreNoFailureOfTheIssues() throws Exception
    {
        project.add(2, "MAJOR", "BUG", "bsl:A", "src/A");
        for (int status : new int[] {403, 404})
        {
            project.hotspotStatus = status;
            LoadedLayer layer = load(BRANCH_ONLY).baseline();
            assertNull(layer.issues().hotspots());
            assertEquals(status == 403 ? FailureKind.FORBIDDEN : FailureKind.NOT_FOUND, layer.hotspotFailure());
            assertNull(layer.failure());
            assertEquals(Completeness.COMPLETE, layer.issues().completeness());
            assertEquals(2, layer.issues().issues().size());
        }
    }

    @Test
    public void failedHotspotsLeaveTheIssuesComplete() throws Exception
    {
        project.add(2, "MAJOR", "BUG", "bsl:A", "src/A");
        project.hotspotStatus = 500;
        LoadedLayer layer = load(BRANCH_ONLY).baseline();
        assertNull(layer.failure());
        assertEquals(FailureKind.SERVER_ERROR, layer.hotspotFailure());
        assertEquals(Completeness.COMPLETE, layer.issues().completeness());
        assertEquals(Completeness.PARTIAL, layer.issues().hotspots());
        assertEquals(2, layer.issues().issues().size());
    }

    @Test
    public void hotspotsThatChangeWhileTheyAreReadAreReadAgain() throws Exception
    {
        project.hotspots = 1_000;
        project.beforeHotspotPage2 = () ->
        {
            project.beforeHotspotPage2 = () ->
            {
            };
            project.hotspots = 1_001;
        };
        LoadedLayer layer = load(BRANCH_ONLY).baseline();
        assertEquals(Completeness.COMPLETE, layer.issues().hotspots());
        assertEquals(1_001, layer.issues().issues().size());

        project.hotspots = 1_000;
        project.beforeHotspotPage2 = () -> project.hotspots++;
        layer = load(BRANCH_ONLY).baseline();
        assertEquals(Completeness.PARTIAL, layer.issues().hotspots());
        assertEquals(Completeness.COMPLETE, layer.issues().completeness());
    }

    @Test
    public void refusedHotspotsStayInTheCacheAsEarlierOnes() throws Exception
    {
        project.add(2, "MAJOR", "BUG", "bsl:A", "src/A");
        project.hotspots = 1;
        cache.storeIssues(load(BRANCH_ONLY).baseline());
        project.hotspotStatus = 403;
        project.analyses.set(0, "A2");
        cache.storeIssues(load(BRANCH_ONLY).baseline());

        LoadedLayer cached = loader.cached(BRANCH_ONLY).orElseThrow().baseline();
        assertEquals("A2", cached.issues().analysisId());
        assertEquals(3, cached.issues().issues().size());
        assertEquals(Map.of("H0", "A1"), cached.issues().carriedOver());
        assertEquals(Completeness.PARTIAL, cached.issues().hotspots());
        assertEquals(Completeness.COMPLETE, cached.issues().completeness());
    }

    @Test
    public void theDateOfTheBranchReplacesARefusedListOfAnalyses() throws Exception
    {
        project.add(700, "MAJOR", "BUG", "bsl:A", "src/A");
        project.analysesStatus = 403;
        List<String> dates = new ArrayList<>(List.of("D1", "D2"));
        project.server.on("/api/project_branches/list", exchange -> StubSonarServer.answer(exchange, 200,
            "{\"branches\":[{\"name\":\"other\",\"analysisDate\":\"D0\"},{\"name\":\"main\",\"isMain\":true,"
                + "\"analysisDate\":\"" + (dates.size() > 1 ? dates.remove(0) : dates.get(0)) + "\"}]}"));
        LoadedLayer layer = load(BRANCH_ONLY).baseline();
        assertEquals(Completeness.COMPLETE, layer.issues().completeness());
        assertEquals("a new analysis meanwhile", 4, project.requests("/api/issues/search"));
        assertEquals("D2", layer.analysis().date());
        assertEquals(layer.analysis().identity(layer.scope()), layer.issues().analysisId());
        assertNotNull(layer.issues().analysisId());
        assertNull(layer.issues().revision());
    }

    @Test
    public void severalPagesOfAnUnknownAnalysisArePartial() throws Exception
    {
        project.add(3, "MAJOR", "BUG", "bsl:A", "src/A");
        project.hotspots = 501;
        project.analysesStatus = 403;
        project.server.respond("/api/project_branches/list", 403, "{}");
        LoadedLayer layer = load(BRANCH_ONLY).baseline();
        assertEquals("one answer is of one analysis", Completeness.COMPLETE, layer.issues().completeness());
        assertEquals(Completeness.PARTIAL, layer.issues().hotspots());
        assertNull(layer.issues().analysisId());

        project.add(700, "MAJOR", "BUG", "bsl:A", "src/A");
        layer = load(BRANCH_ONLY).baseline();
        assertEquals(Completeness.PARTIAL, layer.issues().completeness());
        assertNull(layer.failure());
    }

    /** Loads a branch for which the server gives an empty list of issues and does not tell the last analysis. */
    private LoadedLayer loadEmpty(int analysesStatus, int projectStatus) throws SonarServerException
    {
        project.analysesStatus = analysesStatus;
        project.server.respond("/api/project_branches/list", analysesStatus, "{\"branches\":[]}");
        project.server.respond("/api/components/show", projectStatus, "{\"component\":{\"key\":\"trade\"}}");
        return load(BRANCH_ONLY).baseline();
    }

    @Test
    public void aProjectThatWasNeverAnalysedIsNotClean() throws Exception
    {
        project.analyses.clear();
        LoadedLayer layer = loadEmpty(200, 200);
        assertFalse(layer.isLoaded());
        assertEquals(FailureKind.NOT_ANALYSED, layer.failure());
    }

    @Test
    public void aMissingProjectIsNotClean() throws Exception
    {
        LoadedLayer layer = loadEmpty(404, 404);
        assertFalse(layer.isLoaded());
        assertEquals(FailureKind.NOT_FOUND, layer.failure());
    }

    @Test
    public void aProjectThatMayNotBeReadCountsAsMissing() throws Exception
    {
        LoadedLayer layer = loadEmpty(403, 403);
        assertFalse(layer.isLoaded());
        assertEquals(FailureKind.NOT_FOUND, layer.failure());
    }

    /** As when the branch is deleted between the choice of the scope and the load of its issues. */
    @Test
    public void aMissingBranchIsNotAMissingProject() throws Exception
    {
        project.analysesStatus = 404;
        project.server.respond("/api/project_branches/list", 200, "{\"branches\":[]}");
        project.server.on("/api/components/show", exchange -> StubSonarServer.answer(exchange,
            StubProject.query(exchange).containsKey("branch") ? 404 : 200, "{\"component\":{\"key\":\"trade\"}}"));
        LoadedLayer layer = load(BRANCH_ONLY).baseline();
        assertFalse(layer.isLoaded());
        assertEquals(FailureKind.BRANCH_NOT_FOUND, layer.failure());
    }

    @Test
    public void withRefusedAnalysesAnEmptyListProvesNothing() throws Exception
    {
        LoadedLayer layer = loadEmpty(403, 200);
        assertFalse(layer.isLoaded());
        assertEquals(FailureKind.ANALYSES_REFUSED, layer.failure());
    }

    /** Loads an empty list of a branch whose history is refused, while the list of branches tells a date. */
    private LoadedLayer loadEmptyWithDateOfTheBranch(int projectStatus) throws SonarServerException
    {
        project.analysesStatus = 403;
        project.server.respond("/api/project_branches/list", 200,
            "{\"branches\":[{\"name\":\"main\",\"isMain\":true,\"analysisDate\":\"D1\"}]}");
        project.server.respond("/api/components/show", projectStatus, "{\"component\":{\"key\":\"trade\"}}");
        return load(BRANCH_ONLY).baseline();
    }

    /** As with a token that may run an analysis, but not read the project. */
    @Test
    public void theDateOfTheBranchDoesNotProveThatTheProjectMayBeRead() throws Exception
    {
        LoadedLayer layer = loadEmptyWithDateOfTheBranch(403);
        assertFalse(layer.isLoaded());
        assertEquals(FailureKind.NOT_FOUND, layer.failure());
    }

    @Test
    public void aReadableProjectWithTheDateOfTheBranchIsClean() throws Exception
    {
        LoadedLayer layer = loadEmptyWithDateOfTheBranch(200);
        assertNull(layer.failure());
        assertEquals(Completeness.COMPLETE, layer.issues().completeness());
        assertEquals("D1", layer.analysis().date());
        assertEquals(List.of(), layer.issues().issues());
    }

    @Test
    public void anAnalysedProjectWithoutIssuesIsClean() throws Exception
    {
        LoadedLayer layer = load(BRANCH_ONLY).baseline();
        assertNull(layer.failure());
        assertEquals(Completeness.COMPLETE, layer.issues().completeness());
        assertEquals(List.of(), layer.issues().issues());
    }

    @Test
    public void onlyTheConsumerWritesTheCacheAndNeverAnOlderLoad() throws Exception
    {
        project.add(1, "MAJOR", "BUG", "bsl:A", "src/A");
        LoadedLayer older = load(BRANCH_ONLY).baseline();
        assertEquals("loading does not store", Optional.empty(), loader.cached(BRANCH_ONLY));
        project.add(1, "MAJOR", "BUG", "bsl:A", "src/A");
        LoadedLayer newer = load(BRANCH_ONLY).baseline();

        cache.storeIssues(newer);
        cache.storeIssues(older);
        assertEquals(newer.issues(), loader.cached(BRANCH_ONLY).orElseThrow().baseline().issues());

        answerRequests("{\"pullRequests\":[{\"key\":\"17\",\"analysisDate\":\"D1\"}]}");
        cache.storeIssues(load(WITH_REQUEST).mergeRequest());
        cache.storeIssues(newer);
        assertTrue("the order is that of one scope", loader.cached(WITH_REQUEST).orElseThrow().mergeRequestLayer()
            .isPresent());
    }

    @Test
    public void aNewAnalysisMeanwhileIsReadAgain() throws Exception
    {
        project.add(3, "MAJOR", "BUG", "bsl:A", "src/A");
        project.analyses.addAll(List.of("A2"));
        LoadedLayer layer = load(BRANCH_ONLY).baseline();
        assertEquals(Completeness.COMPLETE, layer.issues().completeness());
        assertEquals("A2", layer.analysis().key());
        assertEquals(3, project.requests(ANALYSES));
        assertEquals(2, project.requests("/api/issues/search"));
    }

    @Test
    public void analysesThatGoOnMakeTheLayerPartial() throws Exception
    {
        project.add(3, "MAJOR", "BUG", "bsl:A", "src/A");
        project.analyses.addAll(List.of("A2", "A3", "A4"));
        LoadedLayer layer = load(BRANCH_ONLY).baseline();
        assertEquals(Completeness.PARTIAL, layer.issues().completeness());
        assertNull(layer.failure());
        assertNull("the issues are of two analyses", layer.issues().revision());
        assertFalse(layer.analysis().isKnown());
        assertEquals("read once more, not forever", 2, project.requests("/api/issues/search"));
        cache.storeIssues(layer);
        assertEquals(Optional.empty(), loader.cached(BRANCH_ONLY));
    }

    @Test
    public void aFailedMergeRequestDoesNotTakeTheBranchWithIt() throws Exception
    {
        project.add(3, "MAJOR", "BUG", "bsl:A", "src/A");
        project.server.respond("/api/project_pull_requests/list", 500, "{}");
        LoadedIssues loaded = load(WITH_REQUEST);
        assertTrue(loaded.baseline().isLoaded());
        assertFalse(loaded.mergeRequest().isLoaded());
        assertEquals(FailureKind.SERVER_ERROR, loaded.mergeRequest().failure());
    }

    @Test
    public void completeListsCanBeReadBackWithoutTheServer() throws Exception
    {
        project.add(700, "MAJOR", "BUG", "bsl:A", "src/A");
        project.hotspots = 1;
        project.issueFields = ",\"hash\":\"0cc1\",\"textRange\":"
            + "{\"startLine\":1,\"endLine\":2,\"startOffset\":3,\"endOffset\":4}";
        LoadedLayer loaded = load(BRANCH_ONLY).baseline();
        assertEquals("0cc1", loaded.issues().issues().get(0).lineHash());
        cache.storeIssues(loaded);
        project.failingPage = 2;
        LoadedLayer partial = load(BRANCH_ONLY).baseline();
        assertEquals(Completeness.PARTIAL, partial.issues().completeness());
        cache.storeIssues(partial);

        ServerIssuesLoader offline =
            new ServerIssuesLoader(project.client, new ServerDataCache(folder, project.server.url()));
        LoadedLayer cached = offline.cached(BRANCH_ONLY).orElseThrow().baseline();
        assertEquals("the partial list did not replace it", loaded.issues(), cached.issues());
        assertEquals(loaded.analysis(), cached.analysis());
        assertEquals(Optional.empty(), offline.cached(scope(REQUEST)).flatMap(LoadedIssues::mergeRequestLayer));
        assertEquals("another server has its own lists", Optional.empty(),
            new ServerIssuesLoader(project.client, new ServerDataCache(folder, "https://other.example.org"))
                .cached(BRANCH_ONLY));
    }

    @Test
    public void theScopeCanBeReadBack()
    {
        cache.storeScope("feature/x", WITH_REQUEST);
        cache.storeScope(null, BRANCH_ONLY);
        assertEquals(Optional.of(WITH_REQUEST), cache.scope(StubProject.KEY, "feature/x"));
        assertEquals(Optional.of(BRANCH_ONLY), cache.scope(StubProject.KEY, null));
        assertEquals(Optional.empty(), cache.scope(StubProject.KEY, "feature/y"));
    }

    @Test
    public void aServerWithoutBranchesGetsNoBranch() throws Exception
    {
        ServerScope community = new ServerScope(StubProject.KEY, "main", false, null,
            ServerScope.Reason.NO_BRANCH_SUPPORT, "main", false);
        assertTrue(load(community).baseline().isLoaded());
        assertTrue(project.server.requests().stream().noneMatch(request -> request.contains("branch=")));
    }

    @Test
    public void componentKeysLoseTheScopeOldServersAdd()
    {
        List<String> keys = ComponentKeys.withoutScope(List.of(component("trade:src/M.bsl:PULL_REQUEST:17"),
            component("trade:src/M.bsl:BRANCH:release/1"), component("trade:src/M.bsl"), component("trade"),
            component("trade:PULL_REQUEST:17"), component("other:src/M.bsl")), "trade").stream()
            .map(SonarIssue::componentKey).toList();
        assertEquals(List.of("trade:src/M.bsl", "trade:src/M.bsl", "trade:src/M.bsl", "trade", "trade",
            "other:src/M.bsl"), keys);
    }

    private static SonarIssue component(String key)
    {
        return new SonarIssue("I", "bsl:A", SonarSeverity.MAJOR, SonarIssueType.BUG, key, "m", 1);
    }

    @Test
    public void theTokenIsNotWritten() throws Exception
    {
        project.add(1, "MAJOR", "BUG", "bsl:A", "src/A");
        cache.storeIssues(load(BRANCH_ONLY).baseline());
        StubSonarServer server = project.server;
        assertTrue(server.authHeaders().get(0).contains("secret-token"));
        try (var files = Files.walk(folder))
        {
            List<Path> written = files.filter(Files::isRegularFile).toList();
            assertEquals(1, written.size());
            for (Path file : written)
            {
                assertTrue(file.toString(), file.getFileName().toString().matches("[0-9a-f]{64}\\.gz"));
                try (var input = new GZIPInputStream(Files.newInputStream(file)))
                {
                    String content = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                    assertFalse(content.contains("secret-token"));
                    assertFalse(content.contains(server.url()));
                }
            }
        }
    }
}
