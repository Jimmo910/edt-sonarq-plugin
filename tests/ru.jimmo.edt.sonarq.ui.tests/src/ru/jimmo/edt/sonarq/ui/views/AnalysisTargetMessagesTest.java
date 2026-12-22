/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.provider.AnalysisTarget;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests that the confirmation names what is really going to be overwritten. */
public class AnalysisTargetMessagesTest
{
    private static final String PROJECT_KEY = "shop";

    private static void assertNames(AnalysisTarget target, String... names)
    {
        String question = AnalysisTargetMessages.question(target, PROJECT_KEY);
        assertTrue(question, question.contains('"' + PROJECT_KEY + '"'));
        for (String name : names)
        {
            assertTrue(question, question.contains('"' + name + '"'));
        }
    }

    @Test
    public void everyQuestionNamesTheProjectAndTheBranch()
    {
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "trunk", "trunk", "trunk"), "trunk");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "trunk", null, "trunk"), "trunk");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.EXISTING_BRANCH, "develop", "develop", "trunk"),
            "develop");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "feature/x", null), "feature/x");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, null, null));
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "feature/x", "trunk"),
            "feature/x", "trunk");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, null, "trunk"), "trunk");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.PIPELINE_DECIDES, null, "feature/x", "trunk"), "trunk");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.PIPELINE_DECIDES, null, "feature/x", null));
    }

    /** The local branch must not look like the destination when the pipeline is not told about it. */
    @Test
    public void thePipelineQuestionNamesThePlaceholderAndNotTheLocalBranch()
    {
        String question = AnalysisTargetMessages.question(
            new AnalysisTarget(AnalysisTarget.Kind.PIPELINE_DECIDES, null, "feature/x", "trunk"), PROJECT_KEY);

        assertTrue(question, question.contains("{branch}"));
        assertFalse(question, question.contains("feature/x"));
    }

    @Test
    public void theTitleTellsTheMainBranchFromTheOnlyAnalysis()
    {
        assertEquals(Messages.Analysis_Confirm_MainTitle, AnalysisTargetMessages.title(
            new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "main", "main", "main")));
        assertEquals(Messages.Analysis_Confirm_OnlyTitle, AnalysisTargetMessages.title(
            new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "main", "main")));
    }
}
