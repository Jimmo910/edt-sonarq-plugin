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
            CheckConditions.ofCheck(new CheckConditions("", "all"), NOW, "1.0", NOW));
        assertNull("the settings name another one", CheckConditions.ofCheck(NOW, NOW, "0.9", NOW));
        assertNull(CheckConditions.ofCheck(NOW, NOW, null, NOW));
        assertNull(CheckConditions.ofCheck(NOW, NOW, "", new CheckConditions("", "all")));
    }

    @Test
    public void theRulesMustNotChange()
    {
        CheckConditions other = new CheckConditions("1.0", "some");
        assertNull(CheckConditions.ofCheck(other, NOW, "1.0", NOW));
        assertNull("changed and changed back", CheckConditions.ofCheck(NOW, other, "1.0", NOW));
        assertNull(CheckConditions.ofCheck(NOW, NOW, "1.0", other));
        assertNull(CheckConditions.ofCheck(null, NOW, "1.0", NOW));
        assertNull(CheckConditions.ofCheck(NOW, null, "1.0", NOW));
        assertNull(CheckConditions.ofCheck(NOW, NOW, "1.0", null));
    }
}
