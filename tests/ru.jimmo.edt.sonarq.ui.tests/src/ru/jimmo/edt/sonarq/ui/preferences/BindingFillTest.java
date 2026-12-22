/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.osgi.util.NLS;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link BindingFill} with a project folder outside git. */
public class BindingFillTest
{
    private static final String FILE = "src/a.bsl";

    private StubSonarServer server;

    private Path folder;

    @Before
    public void setUp() throws IOException
    {
        server = new StubSonarServer();
        folder = Files.createTempDirectory("sonarq-fill-test");
        Files.createDirectories(folder.resolve("src"));
        Files.createFile(folder.resolve(FILE));
    }

    @After
    public void tearDown()
    {
        server.close();
        TempDirectories.delete(folder);
    }

    private void serveProjects(String components)
    {
        server.respond("/api/components/search", 200, "{\"components\":[" + components + "]}");
    }

    private void serveFiles(String... paths)
    {
        List<String> items = List.of(paths).stream().map(path -> "{\"path\":\"" + path + "\"}").toList();
        server.respond("/api/components/tree", 200, "{\"components\":[" + String.join(",", items) + "]}");
    }

    private BindingFill fill()
    {
        return new BindingFill(SonarConnection.of(server.url(), "token", 10), folder);
    }

    private BindingFill.Outcome search()
    {
        return fill().search("Trade", new NullProgressMonitor());
    }

    private BindingFill.Outcome check()
    {
        return fill().checkPrefix("k1", new NullProgressMonitor());
    }

    @Test
    public void aFoundProjectFillsBothFields()
    {
        serveProjects("{\"key\":\"k1\",\"name\":\"Trade\"}");
        serveFiles(FILE);
        BindingFill.Outcome outcome = search();
        assertEquals("k1", outcome.projectKey());
        assertEquals("", outcome.pathPrefix());
        assertEquals(NLS.bind(Messages.PropertyPage_FindLikely, "Trade") + ' '
            + NLS.bind(Messages.PropertyPage_PrefixPassed, 1, 1), outcome.message());
        assertTrue(outcome.choices().isEmpty());
    }

    @Test
    public void similarProjectsAreOfferedAndNothingIsFilled()
    {
        serveProjects("{\"key\":\"k2\",\"name\":\"Trade_old\"}");
        BindingFill.Outcome outcome = search();
        assertNull(outcome.projectKey());
        assertNull(outcome.pathPrefix());
        assertEquals(List.of(new BindingCandidate("k2", "Trade_old", false)), outcome.choices());
    }

    @Test
    public void nothingFoundNamesWhatWasSearched()
    {
        serveProjects("");
        BindingFill.Outcome outcome = search();
        assertEquals(NLS.bind(Messages.PropertyPage_FindNone, "Trade"), outcome.message());
        assertTrue(outcome.choices().isEmpty());
    }

    @Test
    public void aServerFailureIsExplained()
    {
        server.respond("/api/components/search", 403, "");
        assertEquals(NLS.bind(Messages.PreferencePage_TestFailure,
            NLS.bind(Messages.ServerFailure_Forbidden, "403")), search().message());
    }

    @Test
    public void aTypedKeyGetsItsPrefix()
    {
        serveFiles(FILE);
        BindingFill.Outcome outcome = check();
        assertNull(outcome.projectKey());
        assertEquals("", outcome.pathPrefix());
        assertEquals(NLS.bind(Messages.PropertyPage_PrefixPassed, 1, 1), outcome.message());
    }

    @Test
    public void aWrongPrefixIsNotFilled()
    {
        serveFiles("other/src/b.bsl");
        BindingFill.Outcome outcome = check();
        assertNull(outcome.pathPrefix());
        assertEquals(Messages.PropertyPage_PrefixFailed, outcome.message());
    }

    @Test
    public void aServerWithoutFilesIsExplained()
    {
        serveFiles();
        assertEquals(Messages.PropertyPage_PrefixNoFiles, check().message());
    }

    @Test
    public void aMistypedKeyIsNamed()
    {
        server.respond("/api/components/tree", 404, "");
        assertEquals(NLS.bind(Messages.PropertyPage_KeyNotFound, "k1"), check().message());
    }

    @Test
    public void aClosedPageStopsTheWork()
    {
        NullProgressMonitor monitor = new NullProgressMonitor();
        monitor.setCanceled(true);
        assertThrows(OperationCanceledException.class, () -> fill().search("Trade", monitor));
    }
}
