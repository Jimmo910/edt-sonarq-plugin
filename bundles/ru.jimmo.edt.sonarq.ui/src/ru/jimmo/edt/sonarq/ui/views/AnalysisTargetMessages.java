/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.provider.AnalysisTarget;
import ru.jimmo.edt.sonarq.core.provider.AnalysisTargetException;
import ru.jimmo.edt.sonarq.ui.Messages;

/** The texts that name an {@link AnalysisTarget} to the user. */
final class AnalysisTargetMessages
{
    private AnalysisTargetMessages()
    {
    }

    /**
     * The title of the confirmation dialog.
     *
     * @param target the target, not {@code null}
     * @return the title, never {@code null}
     */
    static String title(AnalysisTarget target)
    {
        return switch (target.kind())
        {
            case MAIN_BRANCH -> Messages.Analysis_Confirm_MainTitle;
            case ONLY_ANALYSIS -> Messages.Analysis_Confirm_OnlyTitle;
            case EXISTING_BRANCH, NEW_BRANCH -> Messages.Analysis_Confirm_BranchTitle;
            case PIPELINE_DECIDES -> Messages.Analysis_Confirm_PipelineTitle;
        };
    }

    /**
     * The question of the confirmation dialog.
     *
     * @param target the target, not {@code null}
     * @param projectKey the SonarQube project key, not {@code null}
     * @return the question, never {@code null}
     */
    static String question(AnalysisTarget target, String projectKey)
    {
        boolean localKnown = target.localBranch() != null;
        String main = target.mainBranch();
        return switch (target.kind())
        {
            case MAIN_BRANCH -> NLS.bind(localKnown ? Messages.Analysis_Confirm_MainBody
                : Messages.Analysis_Confirm_MainUnknownBody, target.branch(), projectKey);
            case ONLY_ANALYSIS -> localKnown
                ? NLS.bind(main != null ? Messages.Analysis_Confirm_OnlyMainBody : Messages.Analysis_Confirm_OnlyBody,
                    new Object[] { target.localBranch(), projectKey, main })
                : NLS.bind(main != null ? Messages.Analysis_Confirm_OnlyUnknownMainBody
                    : Messages.Analysis_Confirm_OnlyUnknownBody, projectKey, main);
            case PIPELINE_DECIDES -> NLS.bind(main != null ? Messages.Analysis_Confirm_PipelineMainBody
                : Messages.Analysis_Confirm_PipelineBody, projectKey, main);
            case EXISTING_BRANCH, NEW_BRANCH ->
                NLS.bind(Messages.Analysis_Confirm_BranchBody, target.branch(), projectKey);
        };
    }

    /**
     * Explains why an analysis was refused.
     *
     * @param reason what could not be established, not {@code null}
     * @param projectKey the SonarQube project key, not {@code null}
     * @return the explanation, never {@code null}
     */
    static String refusal(AnalysisTargetException.Reason reason, String projectKey)
    {
        return switch (reason)
        {
            case EDITION_UNKNOWN -> Messages.Analysis_Refused_EditionUnknown;
            case MAIN_BRANCH_UNKNOWN -> NLS.bind(Messages.Analysis_Refused_MainBranchUnknown, projectKey);
            case EXPANDABLE_NAME -> Messages.Analysis_Refused_ExpandableName;
        };
    }
}
