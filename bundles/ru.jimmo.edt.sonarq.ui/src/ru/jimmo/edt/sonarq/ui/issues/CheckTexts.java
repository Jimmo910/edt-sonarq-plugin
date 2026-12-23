/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import ru.jimmo.edt.sonarq.core.localanalysis.CheckStage;

/** Says in words how far the check of the whole project is. */
final class CheckTexts
{
    private CheckTexts()
    {
    }

    /**
     * @param progress the progress of a check that was not cancelled, not {@code null}
     * @return the progress without a full stop, never {@code null}
     */
    static String full(RefreshProgress progress)
    {
        if (progress.note() != null)
        {
            return progress.note();
        }
        if (progress.stage() == null)
        {
            return IssuesMessages.State_Checking;
        }
        return switch (progress.stage().kind())
        {
            case ANALYZING -> withTime(IssuesMessages.format(IssuesMessages.State_CheckedOf, progress.loaded(),
                IssuesMessages.count(progress.total(), IssuesMessages.Plural_ModulesOf)),
                progress.stage().minutes());
            case LAST_FILES -> IssuesMessages.format(IssuesMessages.State_CheckedLast, progress.loaded(),
                progress.total());
            case LISTING -> IssuesMessages.State_Listing;
        };
    }

    private static String withTime(String checked, int minutes)
    {
        return switch (minutes)
        {
            case CheckStage.UNKNOWN -> checked;
            case 1 -> IssuesMessages.format(IssuesMessages.State_CheckedMinute, checked);
            case CheckStage.OVER_AN_HOUR -> IssuesMessages.format(IssuesMessages.State_CheckedLong, checked);
            default -> IssuesMessages.format(IssuesMessages.State_CheckedLeft, checked,
                IssuesMessages.count(minutes, IssuesMessages.Plural_MinutesOf));
        };
    }

    /**
     * @param progress the progress of a check that was not cancelled, not {@code null}
     * @return the progress for a narrow panel, never {@code null}
     */
    static String brief(RefreshProgress progress)
    {
        if (progress.note() != null || progress.stage() == null)
        {
            return IssuesMessages.State_Checking;
        }
        return progress.stage().kind() == CheckStage.Kind.LISTING ? IssuesMessages.State_ListingShort
            : IssuesMessages.format(IssuesMessages.State_LoadingShort, progress.loaded(), progress.total());
    }
}
