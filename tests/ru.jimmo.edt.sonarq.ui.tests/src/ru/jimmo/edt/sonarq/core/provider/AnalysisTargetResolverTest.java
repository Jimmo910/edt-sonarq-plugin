/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.Proxy;
import java.util.List;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.ISonarServerClient;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;

/** Tests for {@link AnalysisTargetResolver}: what the server does not say is never guessed. */
public class AnalysisTargetResolverTest
{
    private static final List<BranchInfo> BRANCHES =
        List.of(new BranchInfo("develop", false), new BranchInfo("trunk", true));

    private static ISonarServerClient client(String edition, List<BranchInfo> branches)
    {
        return (ISonarServerClient)Proxy.newProxyInstance(AnalysisTargetResolverTest.class.getClassLoader(),
            new Class<?>[] { ISonarServerClient.class }, (proxy, method, args) -> switch (method.getName())
            {
                case "serverEdition" -> edition;
                case "listBranches" -> branches;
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

            assertEquals(new AnalysisTarget(AnalysisTarget.Kind.NEW_BRANCH, "feature/x", "feature/x"), target);
            assertFalse(target.needsConfirmation());
        }
    }

    @Test
    public void anExistingBranchIsRecognized() throws Exception
    {
        AnalysisTarget target = resolve("developer", BRANCHES, "develop");

        assertEquals(new AnalysisTarget(AnalysisTarget.Kind.EXISTING_BRANCH, "develop", "develop"), target);
        assertTrue(target.needsConfirmation());
    }

    @Test
    public void theMainBranchIsTheOneTheServerNames() throws Exception
    {
        AnalysisTarget target = resolve("developer", BRANCHES, "trunk");

        assertEquals(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "trunk", "trunk"), target);
        assertTrue(target.needsConfirmation());
        assertEquals("a branch merely called main is not the main one here", AnalysisTarget.Kind.NEW_BRANCH,
            resolve("developer", BRANCHES, "main").kind());
    }

    @Test
    public void anUnknownLocalBranchMeansMainWithAQuestion() throws Exception
    {
        AnalysisTarget expected = new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "trunk", null);

        assertEquals(expected, resolve("developer", BRANCHES, null));
        assertEquals(expected, resolve("developer", BRANCHES, ""));
        assertTrue(expected.needsConfirmation());
    }

    @Test
    public void communityHasASingleAnalysisAndAlwaysAsks() throws Exception
    {
        AnalysisTarget target = resolve("community", List.of(), "feature/x");

        assertEquals(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "feature/x"), target);
        assertTrue(target.needsConfirmation());
        assertEquals("feature/x", target.ciBranch());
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
