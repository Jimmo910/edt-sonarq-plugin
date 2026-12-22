/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link BindingInWords}. */
public class BindingInWordsTest
{
    private static final ProjectBinding NONE = new ProjectBinding("", "", "");

    private static final ProjectBinding TRADE = new ProjectBinding("trade", "", "");

    @Test
    public void saysWhereTheIssuesComeFrom()
    {
        assertEquals(Messages.PropertyPage_NowWithoutServer, BindingInWords.describe(TRADE, TRADE, true, true));
        assertEquals(Messages.PropertyPage_NoServer, BindingInWords.describe(TRADE, TRADE, false, false));
        assertEquals(Messages.PropertyPage_NowNone, BindingInWords.describe(NONE, NONE, false, true));
        String explicit = BindingInWords.describe(TRADE, TRADE, false, true);
        String found = BindingInWords.describe(NONE, TRADE, false, true);
        assertTrue(explicit, explicit.contains("trade"));
        assertTrue(found, found.contains("trade") && !found.equals(explicit));
    }
}
