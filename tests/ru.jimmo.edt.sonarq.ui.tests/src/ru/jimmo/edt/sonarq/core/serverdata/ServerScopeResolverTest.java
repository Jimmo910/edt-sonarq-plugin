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

import java.util.List;
import java.util.Optional;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScope.Reason;

/** Tests for {@link ServerScopeResolver}. */
public class ServerScopeResolverTest
{
    private static final String FEATURE = "feature/x";

    private static final MergeRequestInfo TO_MAIN = request("17", FEATURE, "main", "main");

    private static final MergeRequestInfo TO_RELEASE = request("18", FEATURE, "release", "release");

    private static MergeRequestInfo request(String key, String branch, String base, String target)
    {
        return new MergeRequestInfo(key, "", branch, base, target, "", "");
    }

    /** A commercial server; the first branch is the main one. */
    private static ServerCapabilities server(List<String> branches, MergeRequestInfo... requests)
    {
        return new ServerCapabilities(true,
            branches.stream().map(name -> new BranchInfo(name, name.equals(branches.get(0)))).toList(),
            List.of(requests), null, null);
    }

    private static ScopeRequest local(String branch)
    {
        return new ScopeRequest("trade", branch, null, null);
    }

    private static ScopeRequest chosen(ScopeChoice.Kind kind, String value)
    {
        return new ScopeRequest("trade", FEATURE, null, new ScopeChoice(kind, value));
    }

    private static ServerScope resolved(ServerCapabilities server, ScopeRequest request)
    {
        return ((ScopeResolution.Resolved)ServerScopeResolver.resolve(server, request)).scope();
    }

    private static void assertScope(ServerScope scope, String branch, MergeRequestInfo request, Reason reason)
    {
        assertEquals(branch, scope.branch());
        assertEquals(request, scope.mergeRequest());
        assertEquals(reason, scope.reason());
    }

    @Test
    public void communityHasOnlyTheMainBranch()
    {
        ServerCapabilities community =
            new ServerCapabilities(false, List.of(new BranchInfo("main", true)), List.of(), null, null);
        ServerScope scope = resolved(community, local(FEATURE));
        assertScope(scope, "main", null, Reason.NO_BRANCH_SUPPORT);
        assertEquals("requests must not name a branch", AnalysedScope.ofBranch("trade", null), scope.baseline());
        assertEquals(Optional.empty(), scope.mergeRequestScope());
    }

    @Test
    public void anAnalysedBranchIsTheBaseline()
    {
        ServerScope scope = resolved(server(List.of("main", FEATURE)), local(FEATURE));
        assertScope(scope, FEATURE, null, Reason.BRANCH_ANALYSED);
        assertEquals(AnalysedScope.ofBranch("trade", FEATURE), scope.baseline());
        assertEquals("main", scope.baseBranch());
    }

    @Test
    public void anAnalysedBranchGetsItsMergeRequest()
    {
        ServerScope scope = resolved(server(List.of("main", FEATURE), TO_RELEASE), local(FEATURE));
        assertScope(scope, FEATURE, TO_RELEASE, Reason.BRANCH_ANALYSED);
        assertEquals("release", scope.baseBranch());
        assertEquals(Optional.of(AnalysedScope.ofMergeRequest("trade", "18")), scope.mergeRequestScope());
    }

    @Test
    public void aMergeRequestAloneHasItsTargetAsBaseline()
    {
        assertScope(resolved(server(List.of("main", "release"), TO_RELEASE), local(FEATURE)), "release", TO_RELEASE,
            Reason.MERGE_REQUEST_TARGET);
    }

    @Test
    public void aTargetThatIsNotAnalysedGivesWayToTheMainBranch()
    {
        ServerScope scope = resolved(server(List.of("main"), TO_RELEASE), local(FEATURE));
        assertScope(scope, "main", TO_RELEASE, Reason.BRANCH_NOT_ANALYSED);
        assertEquals("git still compares with the target", "release", scope.baseBranch());
    }

    @Test
    public void theTargetIsPreferredToTheBranchTheServerComparedWith()
    {
        MergeRequestInfo request = request("19", FEATURE, "develop", "release");
        ServerScope scope = resolved(server(List.of("main", "develop", "release"), request), local(FEATURE));
        assertScope(scope, "release", request, Reason.MERGE_REQUEST_TARGET);
        assertEquals("git compares with the same branch", "release", scope.baseBranch());
    }

    @Test
    public void theBranchTheServerComparedWithReplacesATargetThatIsNotAnalysed()
    {
        MergeRequestInfo stacked = request("19", FEATURE, "develop", "feature/base");
        ServerScope scope = resolved(server(List.of("main", "develop"), stacked), local(FEATURE));
        assertScope(scope, "develop", stacked, Reason.MERGE_REQUEST_TARGET);
        assertEquals("feature/base", scope.baseBranch());
    }

    @Test
    public void aBranchTheServerDoesNotKnowGetsTheMainOne()
    {
        assertScope(resolved(server(List.of("main", "release")), local(FEATURE)), "main", null,
            Reason.BRANCH_NOT_ANALYSED);
    }

    @Test
    public void aDetachedHeadGetsTheMainBranch()
    {
        assertScope(resolved(server(List.of("main"), TO_MAIN), local(null)), "main", null, Reason.NO_LOCAL_BRANCH);
    }

    @Test
    public void theBranchFromTheSettingsReplacesTheLocalOne()
    {
        ScopeRequest request = new ScopeRequest("trade", "other", FEATURE, null);
        assertScope(resolved(server(List.of("main"), TO_MAIN), request), "main", TO_MAIN,
            Reason.MERGE_REQUEST_TARGET);
    }

    @Test
    public void severalMergeRequestsOfABranchNeedAChoice()
    {
        ScopeResolution.ChoiceNeeded choice = (ScopeResolution.ChoiceNeeded)ServerScopeResolver
            .resolve(server(List.of("main"), TO_MAIN, TO_RELEASE), local(FEATURE));
        assertEquals(List.of(TO_MAIN, TO_RELEASE), choice.candidates());
        assertScope(choice.withoutMergeRequest(), "main", null, Reason.BRANCH_NOT_ANALYSED);
    }

    @Test
    public void theChoiceIsFollowed()
    {
        ServerCapabilities server = server(List.of("main", "release"), TO_MAIN, TO_RELEASE);
        ServerScope request = resolved(server, chosen(ScopeChoice.Kind.MERGE_REQUEST, "18"));
        assertScope(request, "release", TO_RELEASE, Reason.MERGE_REQUEST_TARGET);
        assertFalse(request.choiceDropped());
        assertScope(resolved(server, chosen(ScopeChoice.Kind.BRANCH, "release")), "release", null,
            Reason.BRANCH_CHOSEN);
    }

    @Test
    public void aChoiceThatIsGoneIsDroppedOpenly()
    {
        ServerCapabilities server = server(List.of("main"), TO_MAIN);
        ServerScope request = resolved(server, chosen(ScopeChoice.Kind.MERGE_REQUEST, "99"));
        assertScope(request, "main", TO_MAIN, Reason.MERGE_REQUEST_TARGET);
        assertTrue(request.choiceDropped());
        assertTrue(resolved(server, chosen(ScopeChoice.Kind.BRANCH, "gone")).choiceDropped());
    }

    @Test
    public void whatTheServerDidNotTellIsUnknown()
    {
        ServerCapabilities denied = new ServerCapabilities(false, List.of(), List.of(),
            UnknownScopeReason.MERGE_REQUESTS_UNAVAILABLE, FailureKind.FORBIDDEN);
        assertEquals(
            new ScopeResolution.Unknown(UnknownScopeReason.MERGE_REQUESTS_UNAVAILABLE, FailureKind.FORBIDDEN),
            ServerScopeResolver.resolve(denied, local(FEATURE)));
        ServerCapabilities noMain =
            new ServerCapabilities(true, List.of(new BranchInfo(FEATURE, false)), List.of(), null, null);
        ScopeResolution.Unknown unknown =
            (ScopeResolution.Unknown)ServerScopeResolver.resolve(noMain, local(FEATURE));
        assertEquals(UnknownScopeReason.MAIN_BRANCH_UNKNOWN, unknown.reason());
        assertNull(unknown.failure());
    }
}
