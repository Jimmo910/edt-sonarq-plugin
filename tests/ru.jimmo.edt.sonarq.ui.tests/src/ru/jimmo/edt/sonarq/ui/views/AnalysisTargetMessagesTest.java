/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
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
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "trunk", "trunk"), "trunk");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "trunk", null), "trunk");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.EXISTING_BRANCH, "develop", "develop"), "develop");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "feature/x"), "feature/x");
        assertNames(new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, null));
    }

    @Test
    public void theTitleTellsTheMainBranchFromTheOnlyAnalysis()
    {
        assertEquals(Messages.Analysis_Confirm_MainTitle, AnalysisTargetMessages.title(
            new AnalysisTarget(AnalysisTarget.Kind.MAIN_BRANCH, "main", "main")));
        assertEquals(Messages.Analysis_Confirm_OnlyTitle, AnalysisTargetMessages.title(
            new AnalysisTarget(AnalysisTarget.Kind.ONLY_ANALYSIS, null, "main")));
    }
}
