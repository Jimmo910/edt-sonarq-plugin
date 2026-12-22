/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.scope.TestRepository;
import ru.jimmo.edt.sonarq.core.serverdata.AnalysedText.Origin;
import ru.jimmo.edt.sonarq.core.serverdata.AnalysedText.State;
import ru.jimmo.edt.sonarq.core.state.IssueMapping;

/** Tests for {@link AnalysedTextSource}. */
public class AnalysedTextSourceTest
{
    private static final AnalysedScope BRANCH = AnalysedScope.ofBranch(StubProject.KEY, "main");

    private static final AnalysedScope REQUEST = AnalysedScope.ofMergeRequest(StubProject.KEY, "17");

    private static final String RAW = "/api/sources/raw";

    private static final String IN_GIT = "\uFEFFПроцедура А()\r\n\tБ = 1;\r\nКонецПроцедуры\r\n";

    private static final String ON_SERVER = "// server\n";

    private StubProject project;

    private Path temp;

    private RepositoryFacts facts;

    private String revision;

    private volatile int sourceStatus = 200;

    private volatile int scopeStatus = 200;

    @Before
    public void setUp() throws Exception
    {
        project = new StubProject();
        temp = Files.createTempDirectory("sonarq-text-test").toRealPath();
        try (TestRepository repository = new TestRepository(temp.resolve("work")))
        {
            repository.write("conf/src/m.bsl", IN_GIT);
            repository.write("conf/src/lfs.bsl", "version https://git-lfs.github.com/spec/v1\noid sha256:0\n");
            revision = repository.commit();
            repository.write("conf/src/m.bsl", "later\n");
            repository.write("conf/src/later.bsl", "later\n");
            repository.commit();
        }
        facts = RepositoryFacts.read(temp.resolve("work/conf")).orElseThrow();
        project.server.on(RAW, exchange -> StubSonarServer.answer(exchange, sourceStatus, ON_SERVER));
        project.server.on("/api/components/show", exchange -> StubSonarServer.answer(exchange, scopeStatus,
            "{\"component\":{\"key\":\"trade\"}}"));
        project.server.respond("/api/project_pull_requests/list", 200,
            "{\"pullRequests\":[{\"key\":\"17\",\"analysisDate\":\"D1\"}]}");
    }

    @After
    public void tearDown()
    {
        project.close();
        TempDirectories.delete(temp);
    }

    private AnalysisStamp stamp(String commit)
    {
        return new AnalysisStamp("A1", "2026-01-01", commit);
    }

    /** The stub server names this revision for the last analysis. */
    private AnalysisStamp current()
    {
        return stamp(StubProject.REVISION);
    }

    private AnalysedTextSource source(RepositoryFacts repository, AnalysedScope scope, AnalysisStamp analysis)
    {
        return new AnalysedTextSource(project.client,
            new ServerDataCache(temp.resolve("cache"), project.server.url()), repository,
            new IssueMapping(StubProject.KEY, "conf"), scope, analysis);
    }

    private static AnalysedText read(AnalysedTextSource source, String path, SonarIssue... issues)
        throws SonarServerException
    {
        return source.read(path, List.of(issues), new NullProgressMonitor());
    }

    private static SonarIssue issue(int line, String hash)
    {
        return new SonarIssue("I", "bsl:A", SonarSeverity.MAJOR, SonarIssueType.BUG, "trade:conf/src/m.bsl", "m",
            line).withLocation(null, hash);
    }

    private static void assertText(AnalysedText text, Origin origin, String expected)
    {
        assertEquals(State.PRESENT, text.state());
        assertEquals(origin, text.origin());
        assertTrue(text.text().sameLines(SourceText.of(expected)));
    }

    @Test
    public void theTextOfABranchComesFromGit() throws Exception
    {
        AnalysedText text = read(source(facts, BRANCH, stamp(revision)), "src/m.bsl",
            issue(2, SourceText.of("Б=1;").hash(1)), issue(0, ""));
        assertText(text, Origin.GIT, IN_GIT);
        assertEquals(0, project.requests(RAW));
    }

    @Test
    public void aGitTextWithAnotherHashIsNotUsed() throws Exception
    {
        AnalysedText text = read(source(facts, BRANCH, stamp(revision)), "src/m.bsl", issue(2, "0cc1"));
        assertText(text, Origin.SERVER, ON_SERVER);
        assertEquals(1, project.requests(RAW));
    }

    @Test
    public void aRevisionThatIsNotInTheCloneIsReadFromTheServer() throws Exception
    {
        assertText(read(source(facts, BRANCH, current()), "src/m.bsl"), Origin.SERVER, ON_SERVER);
        assertTrue(project.server.requests().stream()
            .anyMatch(request -> request.startsWith(RAW + "?key=trade%3Aconf%2Fsrc%2Fm.bsl&branch=main")));
    }

    @Test
    public void aServerTextIsReadOnce() throws Exception
    {
        read(source(null, BRANCH, current()), "src/m.bsl");
        assertText(read(source(null, BRANCH, current()), "src/m.bsl"), Origin.CACHE, ON_SERVER);
        assertEquals(1, project.requests(RAW));
        read(source(null, BRANCH, current()), "src/n.bsl");
        assertEquals("another file", 2, project.requests(RAW));
    }

    @Test
    public void theCacheWorksWithoutTheServer() throws Exception
    {
        read(source(null, BRANCH, current()), "src/m.bsl");
        project.disconnect();
        assertText(read(source(null, BRANCH, current()), "src/m.bsl"), Origin.CACHE, ON_SERVER);
        AnalysedText other = read(source(null, BRANCH, current()), "src/n.bsl");
        assertEquals(State.UNAVAILABLE, other.state());
        assertTrue(String.valueOf(other.failure()),
            Set.of(FailureKind.CONNECTION_REFUSED, FailureKind.NETWORK).contains(other.failure()));
    }

    @Test
    public void aMergeRequestIsNeverReadFromGit() throws Exception
    {
        AnalysedText text = read(source(facts, REQUEST, new AnalysisStamp("", "D1", null)), "src/m.bsl");
        assertText(text, Origin.SERVER, ON_SERVER);
        assertTrue(project.server.requests().stream()
            .anyMatch(request -> request.startsWith(RAW) && request.endsWith("&pullRequest=17")));
    }

    @Test
    public void aTextOfALaterAnalysisIsNotUsed() throws Exception
    {
        AnalysedTextSource source = source(null, REQUEST, new AnalysisStamp("", "D0", null));
        AnalysedText text = read(source, "src/m.bsl");
        assertEquals(State.UNAVAILABLE, text.state());
        assertEquals(null, text.failure());
        assertEquals("and it is not cached", State.UNAVAILABLE, read(source, "src/m.bsl").state());
    }

    @Test
    public void aFileThatCameLaterIsAbsent() throws Exception
    {
        AnalysedText inGit = read(source(facts, BRANCH, stamp(revision)), "src/later.bsl");
        assertEquals(State.ABSENT, inGit.state());
        assertEquals(Origin.GIT, inGit.origin());
        sourceStatus = 404;
        AnalysedText onServer = read(source(null, BRANCH, current()), "src/later.bsl");
        assertEquals(State.ABSENT, onServer.state());
        assertEquals(Origin.SERVER, onServer.origin());
    }

    @Test
    public void withoutAKnownAnalysisThereIsNoText() throws Exception
    {
        AnalysedText text = read(source(facts, BRANCH, AnalysisStamp.UNKNOWN), "src/m.bsl");
        assertEquals(State.UNAVAILABLE, text.state());
        assertEquals(null, text.failure());
        sourceStatus = 404;
        assertEquals(State.UNAVAILABLE, read(source(null, REQUEST, AnalysisStamp.UNKNOWN), "src/m.bsl").state());
    }

    @Test
    public void aFileALaterAnalysisLacksIsNotAbsent() throws Exception
    {
        sourceStatus = 404;
        AnalysedText text = read(source(null, REQUEST, new AnalysisStamp("", "D0", null)), "src/m.bsl");
        assertEquals(State.UNAVAILABLE, text.state());
        assertEquals("the request itself was answered", null, text.failure());
    }

    @Test
    public void aTextOfAnUnconfirmedAnalysisIsNotUsed() throws Exception
    {
        project.analysesStatus = 403;
        AnalysedTextSource source = source(null, BRANCH, current());
        assertEquals(State.UNAVAILABLE, read(source, "src/m.bsl").state());
        project.server.respond("/api/project_branches/list", 200,
            "{\"branches\":[{\"name\":\"main\",\"isMain\":true,\"analysisDate\":\"2026-01-01\"}]}");
        assertText(read(source, "src/m.bsl"), Origin.SERVER, ON_SERVER);
    }

    @Test
    public void aFileWithIssuesWasThere() throws Exception
    {
        sourceStatus = 404;
        assertEquals(State.UNAVAILABLE,
            read(source(facts, BRANCH, stamp(revision)), "src/later.bsl", issue(1, "")).state());
    }

    @Test
    public void noFileIsAbsentInAScopeThatIsGone() throws Exception
    {
        sourceStatus = 404;
        scopeStatus = 404;
        AnalysedText text = read(source(null, REQUEST, new AnalysisStamp("", "D1", null)), "src/m.bsl");
        assertEquals(State.UNAVAILABLE, text.state());
        assertEquals(FailureKind.NOT_FOUND, text.failure());
    }

    @Test
    public void withoutTheRightTheTextIsUnavailable() throws Exception
    {
        sourceStatus = 403;
        AnalysedText text = read(source(null, BRANCH, current()), "src/m.bsl");
        assertEquals(State.UNAVAILABLE, text.state());
        assertEquals(FailureKind.FORBIDDEN, text.failure());
    }

    @Test
    public void anLfsPointerIsNotTheText() throws Exception
    {
        assertText(read(source(facts, BRANCH, stamp(revision)), "src/lfs.bsl"), Origin.SERVER, ON_SERVER);
    }
}
