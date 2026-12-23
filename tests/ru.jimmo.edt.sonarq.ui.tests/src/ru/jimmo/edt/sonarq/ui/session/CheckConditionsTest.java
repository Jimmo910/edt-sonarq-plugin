/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Tests for {@link CheckConditions}. */
public class CheckConditionsTest
{
    private static final CheckConditions NOW = new CheckConditions("1.0", "all");

    @Test
    public void theEngineIsTheOneThatWasUsed()
    {
        assertEquals("it was installed on the way", NOW,
            CheckConditions.ofCheck(new CheckConditions("", "all"), "1.0", NOW));
        assertNull("the settings name another one", CheckConditions.ofCheck(NOW, "0.9", NOW));
        assertNull(CheckConditions.ofCheck(NOW, null, NOW));
        assertNull(CheckConditions.ofCheck(NOW, "", new CheckConditions("", "all")));
    }

    @Test
    public void theRulesMustNotChange()
    {
        assertNull(CheckConditions.ofCheck(new CheckConditions("1.0", "some"), "1.0", NOW));
        assertNull(CheckConditions.ofCheck(null, "1.0", NOW));
        assertNull(CheckConditions.ofCheck(NOW, "1.0", null));
    }
}
