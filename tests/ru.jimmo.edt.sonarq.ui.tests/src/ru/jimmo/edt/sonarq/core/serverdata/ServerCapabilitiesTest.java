/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;

/** Tests for {@link ServerCapabilities}. */
public class ServerCapabilitiesTest
{
    private static final String BRANCHES = "{\"branches\":[{\"name\":\"main\",\"isMain\":true}]}";

    private StubProject project;

    @Before
    public void setUp() throws IOException
    {
        project = new StubProject();
    }

    @After
    public void tearDown()
    {
        project.close();
    }

    private void answer(String edition, int branches, int requests)
    {
        answer(edition, branches, BRANCHES, requests);
    }

    private void answer(String edition, int branches, String names, int requests)
    {
        project.server.respond("/api/navigation/global", 200, edition);
        project.server.respond("/api/project_branches/list", branches, names);
        project.server.respond("/api/project_pull_requests/list", requests, "{\"pullRequests\":[{\"key\":\"17\"}]}");
    }

    private ServerCapabilities read() throws SonarServerException
    {
        return ServerCapabilities.read(project.client, StubProject.KEY);
    }

    @Test
    public void communityWithoutThePluginHasOneBranch() throws Exception
    {
        answer("{\"edition\":\"community\"}", 200, 404);
        ServerCapabilities server = read();
        assertNull(server.problem());
        assertFalse(server.branchesSupported());
        assertEquals(List.of(new BranchInfo("main", true)), server.branches());
    }

    @Test
    public void communityMayGetItsBranchesFromAPlugin() throws Exception
    {
        answer("{\"edition\":\"community\"}", 200, 200);
        ServerCapabilities server = read();
        assertTrue(server.branchesSupported());
        assertNull(server.problem());
        assertEquals(List.of(new BranchInfo("main", true)), server.branches());
        assertEquals("17", server.mergeRequests().get(0).key());
    }

    @Test
    public void aCommunityThatFailsIsNotTakenForOneWithoutBranches() throws Exception
    {
        answer("{\"edition\":\"community\"}", 200, 500);
        assertEquals(UnknownScopeReason.MERGE_REQUESTS_UNAVAILABLE, read().problem());
    }

    @Test
    public void severalBranchesContradictACommunityWithoutThePlugin() throws Exception
    {
        answer("{\"edition\":\"community\"}", 200,
            "{\"branches\":[{\"name\":\"main\",\"isMain\":true},{\"name\":\"develop\",\"isMain\":false}]}", 404);
        assertEquals(UnknownScopeReason.MERGE_REQUESTS_UNAVAILABLE, read().problem());
    }

    @Test
    public void communityMayKeepItsBranchToItself() throws Exception
    {
        answer("{\"edition\":\"community\"}", 404, 404);
        assertNull(read().problem());
    }

    @Test
    public void commercialEditionsHaveBothLists() throws Exception
    {
        answer("{\"edition\":\"datacenter\"}", 200, 200);
        ServerCapabilities server = read();
        assertTrue(server.branchesSupported());
        assertNull(server.problem());
        assertEquals("17", server.mergeRequests().get(0).key());
    }

    @Test
    public void anUnnamedEditionIsUnknown() throws Exception
    {
        answer("{}", 200, 200);
        assertEquals(UnknownScopeReason.EDITION_UNKNOWN, read().problem());
        assertNull(read().failure());
    }

    @Test
    public void aRefusedEditionIsUnknown() throws Exception
    {
        project.server.respond("/api/navigation/global", 403, "{}");
        assertEquals(UnknownScopeReason.EDITION_UNKNOWN, read().problem());
        assertEquals(FailureKind.FORBIDDEN, read().failure());
    }

    @Test
    public void refusedBranchesAreUnknown() throws Exception
    {
        answer("{\"edition\":\"enterprise\"}", 403, 200);
        assertEquals(UnknownScopeReason.BRANCHES_UNAVAILABLE, read().problem());
        assertEquals(FailureKind.FORBIDDEN, read().failure());
    }

    @Test
    public void refusedMergeRequestsAreUnknown() throws Exception
    {
        answer("{\"edition\":\"developer\"}", 200, 403);
        assertEquals(UnknownScopeReason.MERGE_REQUESTS_UNAVAILABLE, read().problem());
        assertEquals(FailureKind.FORBIDDEN, read().failure());
    }
}
