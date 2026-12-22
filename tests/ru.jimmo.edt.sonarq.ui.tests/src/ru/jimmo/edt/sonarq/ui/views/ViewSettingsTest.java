/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Set;

import org.eclipse.jface.dialogs.DialogSettings;
import org.eclipse.jface.dialogs.IDialogSettings;
import org.junit.Test;

import ru.jimmo.edt.sonarq.ui.issues.Grouping;
import ru.jimmo.edt.sonarq.ui.issues.IssuesTab;
import ru.jimmo.edt.sonarq.ui.issues.SeverityGroup;
import ru.jimmo.edt.sonarq.ui.issues.ViewChoices;

/** Tests for {@link ViewSettings}. */
public class ViewSettingsTest
{
    private final IDialogSettings settings = new DialogSettings("test");

    @Test
    public void theChoicesAreKeptWithoutTheSearch()
    {
        assertEquals(ViewChoices.DEFAULT, new ViewSettings(settings).choices());
        new ViewSettings(settings).store(ViewChoices.DEFAULT.withTab(IssuesTab.WHOLE_PROJECT)
            .withGrouping(Grouping.RULE).toggled(SeverityGroup.OTHER).withSearch("text"));

        ViewChoices kept = new ViewSettings(settings).choices();
        assertEquals(IssuesTab.WHOLE_PROJECT, kept.tab());
        assertEquals(Grouping.RULE, kept.grouping());
        assertEquals(Set.of(SeverityGroup.OTHER), kept.hidden());
        assertEquals("", kept.search());
    }

    @Test
    public void unknownValuesAreIgnored()
    {
        IDialogSettings section = settings.addNewSection("issuesView");
        section.put("tab", "GONE");
        section.put("hiddenSeverities", new String[] { "GONE", "MAJOR" });
        assertEquals(ViewChoices.DEFAULT.toggled(SeverityGroup.MAJOR), new ViewSettings(settings).choices());
    }

    @Test
    public void theProjectIsRemembered()
    {
        assertNull(new ViewSettings(settings).project());
        new ViewSettings(settings).storeProject("Trade");
        assertEquals("Trade", new ViewSettings(settings).project());
    }
}
