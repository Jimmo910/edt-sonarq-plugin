/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.Proxy;
import java.util.List;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.ISonarServerClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;

/** Tests for {@link AnalysisTargetResolver}: what the server does not say is never guessed. */
public class AnalysisTargetResolverTest
{
    private static final List<BranchInfo> BRANCHES =
        List.of(new BranchInfo("develop", false), new BranchInfo("trunk", true));

    private static ISonarServerClient client(String edition, List<BranchInfo> branches)
    {
        return client(edition, branches, false);
    }

    private static ISonarServerClient client(String edition, List<BranchInfo> branches, boolean plugin)
    {
        return (ISonarServerClient)Proxy.newProxyInstance(AnalysisTargetResolverTest.class.getClassLoader(),
            new Class<?>[] { ISonarServerClient.class }, (proxy, method, args) -> switch (method.getName())
            {
                case "serverEdition" -> edition;
                case "listBranches" -> branches;
                case "hasBranchPlugin" -> plugin;
                default -> throw new UnsupportedOperationException(method.getName());
            });
    }

    private static AnalysisTarget resolve(String edition, List<BranchInfo> branches, String local) throws Exception
    {
        return AnalysisTargetResolver.resolve(client(edition, branches), "proj", local);
    }

    private static void assertRefused(AnalysisTargetException.Reason reason, String edition,
        List<BranchInfo> branches) throws Exception
    {
        try
        {
            fail("expected a refusal, got " + resolve(edition, branches, "feature/x"));
        }
        catch (AnalysisTargetException e)
        {
            assertEquals(reason, e.reason());
        }
    }

    @Test
    public void everyCommercialEditionKeepsTheBranchName() throws Exception
    {
        for (String edition : List.of("developer", "enterprise", "datacenter"))
        {
            AnalysisTarget target = resolve(edition, BRANCHES, "feature/x");

            assertEquals(new AnalysisTarget(AnalysisTarget.Kind.NEW_BRANCH, "feature/x", "feature/x", "trunk"),
                target);
            assertFalse(target.needsConfirmation());
        }
    }

    @Test
    public void anExistingBranchIsRecognized() throws Exception
    {
        AnalysisTarget target = resolve("developer", BRANCHES, "develop");

        assertEquals(new AnalysisTarget(AnalysisTarget.Kind.EXISTING_BRANCH, "develop", "develop", "trunk"),
            target);
        assertTrue(target.needsConfirmation());
    }

    @Test
    public void theMainBranchIsTheOneTheServerNames() throws Exception
    {
        AnalysisTarget target = resolve("developer", BRANCHES, "trunk");

        assertEquals(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "trunk", "trunk", "trunk"), target);
        assertTrue(target.needsConfirmation());
        assertEquals("a branch merely called main is not the main one here", AnalysisTarget.Kind.NEW_BRANCH,
            resolve("developer", BRANCHES, "main").kind());
    }

    @Test
    public void anUnknownLocalBranchMeansMainWithAQuestion() throws Exception
    {
        AnalysisTarget expected = new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "trunk", null, "trunk");

        assertEquals(expected, resolve("developer", BRANCHES, null));
        assertEquals(expected, resolve("developer", BRANCHES, ""));
        assertTrue(expected.needsConfirmation());
    }

    @Test
    public void communityHasASingleAnalysisAndAlwaysAsks() throws Exception
    {
        AnalysisTarget target = resolve("community", BRANCHES, "feature/x");

        assertEquals(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "feature/x", "trunk"), target);
        assertTrue(target.needsConfirmation());
        assertEquals("feature/x", target.ciBranch());
    }

    @Test
    public void communityWithABranchPluginKeepsTheBranchName() throws Exception
    {
        assertEquals(new AnalysisTarget(AnalysisTarget.Kind.NEW_BRANCH, "feature/new", "feature/new", "trunk"),
            AnalysisTargetResolver.resolve(client("community", BRANCHES, true), "proj", "feature/new"));
    }

    /** Older servers without branches may not answer the branch request. */
    @Test
    public void communityWithoutAMainBranchNameStillAsks() throws Exception
    {
        AnalysisTarget expected = new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "feature/x", null);

        assertEquals(expected, resolve("community", List.of(), "feature/x"));
        assertEquals(expected, AnalysisTargetResolver.resolve(
            failingClient(new SonarServerException(403, "HTTP 403")), "proj", "feature/x"));
        assertTrue(expected.needsConfirmation());
    }

    @Test
    public void anInterruptedBranchRequestIsNotTakenForAnOldServer()
    {
        SonarServerException interrupted = new SonarServerException(FailureKind.INTERRUPTED, "stop", null);

        assertSame(interrupted, assertThrows(SonarServerException.class,
            () -> AnalysisTargetResolver.resolve(failingClient(interrupted), "proj", "feature/x")));
    }

    /** A community server that fails to list its branches. */
    private static ISonarServerClient failingClient(SonarServerException failure)
    {
        return (ISonarServerClient)Proxy.newProxyInstance(AnalysisTargetResolverTest.class.getClassLoader(),
            new Class<?>[] { ISonarServerClient.class }, (proxy, method, args) ->
            {
                if ("serverEdition".equals(method.getName()))
                {
                    return "community";
                }
                if ("hasBranchPlugin".equals(method.getName()))
                {
                    return Boolean.FALSE;
                }
                throw failure;
            });
    }

    /** The scanner would upload to whatever the property holds, not to the branch the user was told. */
    @Test
    public void namesTheScannerWouldExpandAreRefused()
    {
        assertExpandable("proj", "${sonar.projectVersion}", BRANCHES);
        assertExpandable("proj-${env.X}", "develop", BRANCHES);
        assertExpandable("proj", null, List.of(new BranchInfo("${x}", true)));
    }

    private static void assertExpandable(String projectKey, String local, List<BranchInfo> branches)
    {
        assertEquals(AnalysisTargetException.Reason.EXPANDABLE_NAME, assertThrows(AnalysisTargetException.class,
            () -> AnalysisTargetResolver.resolve(client("developer", branches), projectKey, local)).reason());
    }

    @Test
    public void anUploadIsTheSameOnlyWhileItOverwritesTheSameData()
    {
        AnalysisTarget fresh = new AnalysisTarget(AnalysisTarget.Kind.NEW_BRANCH, "x", "x", "trunk");
        AnalysisTarget only = new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "x", "trunk");

        assertTrue(fresh.sameUpload(new AnalysisTarget(AnalysisTarget.Kind.NEW_BRANCH, "x", "x", "renamed")));
        assertFalse(fresh.sameUpload(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "x", "x", "x")));
        assertFalse(only.sameUpload(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "x", "renamed")));
    }

    @Test
    public void anUnknownEditionIsNotCommunity() throws Exception
    {
        assertRefused(AnalysisTargetException.Reason.EDITION_UNKNOWN, "", BRANCHES);
        assertRefused(AnalysisTargetException.Reason.EDITION_UNKNOWN, "something-new", BRANCHES);
    }

    @Test
    public void aBranchListWithoutAMainBranchIsRefused() throws Exception
    {
        assertRefused(AnalysisTargetException.Reason.MAIN_BRANCH_UNKNOWN, "developer", List.of());
        assertRefused(AnalysisTargetException.Reason.MAIN_BRANCH_UNKNOWN, "developer",
            List.of(new BranchInfo("develop", false)));
    }
}
