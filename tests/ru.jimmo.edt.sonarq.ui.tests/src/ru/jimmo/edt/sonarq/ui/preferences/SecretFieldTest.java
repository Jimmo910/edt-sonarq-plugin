/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Tests for {@link SecretField}. */
public class SecretFieldTest
{
    @Test
    public void aTypedSecretIsNeverReplacedByTheStoredOne()
    {
        assertFalse(SecretField.mayReload("https://old", "https://new", true));
        assertFalse(SecretField.mayReload("https://old", "https://old", true));
    }

    /** Otherwise the token of the earlier server would be sent to another one. */
    @Test
    public void anUntouchedSecretFollowsTheAddress()
    {
        assertTrue(SecretField.mayReload("https://old", "https://new", false));
        assertFalse(SecretField.mayReload("https://old", "https://old", false));
    }
}
