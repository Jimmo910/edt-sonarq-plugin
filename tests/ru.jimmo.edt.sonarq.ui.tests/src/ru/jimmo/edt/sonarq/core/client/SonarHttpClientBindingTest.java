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
import java.util.Optional;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.AlmBinding;
import ru.jimmo.edt.sonarq.core.model.ComponentInfo;
import ru.jimmo.edt.sonarq.core.model.ResultPage;

/** Tests for the {@link IBindingClient} operations of {@link SonarHttpClient}. */
public class SonarHttpClientBindingTest
{
    private static final String BINDING = "/api/alm_settings/get_binding";

    private StubSonarServer server;

    private SonarHttpClient client;

    @Before
    public void setUp() throws IOException
    {
        server = new StubSonarServer();
        client = new SonarHttpClient(SonarConnection.of(server.url(), "token", 10));
    }

    @After
    public void tearDown()
    {
        client.close();
        server.close();
    }

    @Test
    public void searchesProjectsPageByPage() throws Exception
    {
        server.respond("/api/components/search", 200, "{\"paging\":{\"pageIndex\":2,\"pageSize\":1,\"total\":3},"
            + "\"components\":[{\"key\":\"k\",\"name\":\"Торговля\",\"qualifier\":\"TRK\"}]}");
        ResultPage<ComponentInfo> page = client.searchProjectsPage("a b&c", 2);
        assertEquals(List.of(new ComponentInfo("k", "Торговля")), page.items());
        assertTrue(page.hasNext());
        assertEquals(List.of("/api/components/search?qualifiers=TRK&ps=500&p=2&q=a+b%26c"), server.requests());
    }

    @Test
    public void listsFilePaths() throws Exception
    {
        server.respond("/api/components/tree", 200, "{\"paging\":{\"pageIndex\":1,\"pageSize\":500,\"total\":1},"
            + "\"baseComponent\":{\"key\":\"k\"},\"components\":[{\"key\":\"k:conf/src/a.bsl\",\"name\":\"a.bsl\","
            + "\"path\":\"conf/src/a.bsl\"}]}");
        ResultPage<String> page = client.projectFilesPage("k", 1);
        assertEquals(List.of("conf/src/a.bsl"), page.items());
        assertFalse(page.hasNext());
        assertEquals(List.of("/api/components/tree?qualifiers=FIL&ps=500&p=1&component=k"), server.requests());
    }

    @Test
    public void readsTheBoundRepository() throws Exception
    {
        server.respond(BINDING, 200, "{\"key\":\"GitLab\",\"alm\":\"gitlab\",\"repository\":\"96\","
            + "\"repositoryUrl\":\"https://code.example.org/group/trade\",\"monorepo\":false}");
        assertEquals(Optional.of(new AlmBinding("gitlab", "96", "https://code.example.org/group/trade")),
            client.projectBinding("k"));
        assertEquals(List.of(BINDING + "?project=k"), server.requests());
    }

    private void assertBindingUnknown(int status) throws Exception
    {
        server.respond(BINDING, status, "{}");
        assertEquals(Optional.empty(), client.projectBinding("k"));
    }

    @Test
    public void aForbiddenBindingIsUnknown() throws Exception
    {
        assertBindingUnknown(403);
    }

    @Test
    public void aMissingBindingIsUnknown() throws Exception
    {
        assertBindingUnknown(404);
    }

    /** The refusal must not switch the shared client to the other authentication scheme either. */
    @Test
    public void anUnauthorizedBindingIsUnknownAndKeepsTheScheme() throws Exception
    {
        assertBindingUnknown(401);
        server.respond("/api/server/version", 200, "2026.3.0");
        client.serverVersion();
        assertEquals("Bearer token", server.authHeaders().get(server.authHeaders().size() - 1));
    }

    private void assertSchemeKeptAfterBasic(int basicStatus) throws Exception
    {
        server.on(BINDING, exchange ->
        {
            boolean basic = exchange.getRequestHeaders().getFirst("Authorization").startsWith("Basic ");
            StubSonarServer.answer(exchange, basic ? basicStatus : 401, "{}");
        });
        server.respond("/api/server/version", 200, "2026.3.0");
        try
        {
            client.projectBinding("k");
        }
        catch (SonarServerException e)
        {
            assertEquals(basicStatus, e.getStatusCode());
        }
        client.serverVersion();
        List<String> sent = server.authHeaders();
        assertEquals(3, sent.size());
        assertTrue(sent.get(1).startsWith("Basic "));
        assertEquals("Bearer token", sent.get(2));
    }

    @Test
    public void aForbiddenBasicAttemptKeepsTheScheme() throws Exception
    {
        assertSchemeKeptAfterBasic(403);
    }

    @Test
    public void aServerErrorOfTheBasicAttemptKeepsTheScheme() throws Exception
    {
        assertSchemeKeptAfterBasic(500);
    }

    @Test
    public void otherBindingFailuresAreReported()
    {
        server.respond(BINDING, 500, "");
        assertEquals(FailureKind.SERVER_ERROR,
            assertThrows(SonarServerException.class, () -> client.projectBinding("k")).getKind());
    }

    @Test
    public void aForeignAnswerIsReported()
    {
        server.respond("/api/components/tree", 200, "{}");
        assertEquals(FailureKind.NOT_SONARQUBE,
            assertThrows(SonarServerException.class, () -> client.projectFilesPage("k", 1)).getKind());
    }

    @Test
    public void aCancelledMonitorStopsTheCalls()
    {
        server.respond(BINDING, 200, "{}");
        NullProgressMonitor monitor = new NullProgressMonitor();
        monitor.setCanceled(true);
        assertThrows(OperationCanceledException.class,
            () -> RequestCancellation.callWith(monitor, () -> client.projectBinding("k")));
        assertTrue(server.requests().isEmpty());
    }
}
