/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.merge.AnalysedFile;
import ru.jimmo.edt.sonarq.core.merge.LiveAnalysis;
import ru.jimmo.edt.sonarq.core.merge.MergeCase;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.state.Acceptance;
import ru.jimmo.edt.sonarq.core.state.FileTicket;
import ru.jimmo.edt.sonarq.core.state.IssueMapping;
import ru.jimmo.edt.sonarq.core.state.Layer;
import ru.jimmo.edt.sonarq.core.state.ProjectIssues;

/** Follows a merge request from the answers of the server to the merged snapshot. */
public class MergeRequestDataTest
{
    private static final String PATH = "src/A/Module.bsl";

    private static final String OLD = "Порог = 5;\nСообщить(Порог);\nГотово = Истина;";

    private static final String CURRENT = "Порог = Предел();\nСообщить(Порог);\nГотово = Истина;\nРазмер = 7;";

    private static final IssueMapping MAPPING = new IssueMapping(StubProject.KEY, "conf");

    private static final ServerScope SCOPE = new ServerScope(StubProject.KEY, "main", true,
        new MergeRequestInfo("17", "Orders", "feature/x", "main", "main", "D1", ""),
        ServerScope.Reason.MERGE_REQUEST_TARGET, "main", false);

    private StubProject project;

    private Path folder;

    private ServerDataCache cache;

    @Before
    public void setUp() throws IOException
    {
        project = new StubProject();
        project.onlyInMergeRequests = true;
        project.add(1, "MAJOR", "CODE_SMELL", MergeCase.MAGIC, "conf/src/A");
        project.server.respond("/api/project_pull_requests/list", 200,
            "{\"pullRequests\":[{\"key\":\"17\",\"analysisDate\":\"D1\"}]}");
        project.server.respond("/api/sources/raw", 200, OLD);
        folder = Files.createTempDirectory("sonarq-request-test");
        cache = new ServerDataCache(folder, project.server.url());
    }

    @After
    public void tearDown()
    {
        project.close();
        TempDirectories.delete(folder);
    }

    private static LiveAnalysis live(SourceText text, int line)
    {
        return new LiveAnalysis("engine", text, Set.of(MergeCase.MAGIC), List.of(new SonarIssue("", MergeCase.MAGIC,
            SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL, "trade:conf/" + PATH, "m", line)));
    }

    private Acceptance acceptAnalysed(ProjectIssues store, FileTicket ticket, Layer layer, LoadedLayer loaded)
        throws Exception
    {
        AnalysedText analysed = new AnalysedTextSource(project.client, cache, null, MAPPING, loaded.scope(),
            loaded.analysis()).read(PATH, loaded.issues().issues(), new NullProgressMonitor());
        assertEquals(AnalysedText.State.PRESENT, analysed.state());
        return store.acceptAnalysed(ticket, layer,
            AnalysedFile.analysed(PATH, loaded.issues().analysisId(), live(analysed.text(), 1)));
    }

    @Test
    public void newAndFixedIssuesOfAMergeRequestAreFound() throws Exception
    {
        LoadedIssues loaded = new ServerIssuesLoader(project.client, cache).load(SCOPE, new NullProgressMonitor());
        ProjectIssues store = new ProjectIssues(Runnable::run);
        store.bind(MAPPING);
        store.acceptRefresh(store.startRefresh(Layer.BASELINE), loaded.baseline().issues());
        store.acceptRefresh(store.startRefresh(Layer.MERGE_REQUEST), loaded.mergeRequest().issues());
        assertEquals("I0@1*#I0", MergeCase.describe(store.merged().files().get(PATH)));

        SourceText current = SourceText.of(CURRENT);
        FileTicket ticket = store.textChanged(PATH, current, null);
        assertEquals(Acceptance.ACCEPTED, acceptAnalysed(store, ticket, Layer.BASELINE, loaded.baseline()));
        assertEquals(Acceptance.ACCEPTED,
            acceptAnalysed(store, ticket, Layer.MERGE_REQUEST, loaded.mergeRequest()));
        assertEquals(Acceptance.ACCEPTED, store.acceptLive(ticket, live(current, 4)));

        assertEquals("+MagicNumber@4 | hidden I0", MergeCase.describe(store.merged().files().get(PATH)));
        assertEquals("a text of another analysis is not taken", Acceptance.OUTDATED,
            store.acceptAnalysed(ticket, Layer.MERGE_REQUEST, AnalysedFile.absent(PATH,
                new AnalysisStamp("", "D2", null).identity(loaded.mergeRequest().scope()))));
    }

    @Test
    public void mergeRequestsAnalysedAtTheSameTimeDiffer()
    {
        AnalysisStamp stamp = new AnalysisStamp("", "D1", null);
        assertNotEquals(stamp.identity(SCOPE.mergeRequestScope().orElseThrow()), stamp.identity(SCOPE.baseline()));
        assertEquals(null, AnalysisStamp.UNKNOWN.identity(SCOPE.baseline()));
    }
}
