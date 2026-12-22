/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

/** Tests for {@link SecretField}. Needs a display. */
public class SecretFieldTest
{
    private static final String OLD = "https://old";

    private static final String NEW = "https://new";

    private Shell shell;

    private SecretField field;

    @Before
    public void setUp()
    {
        Assume.assumeTrue("needs a virtual display",
            System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY") != null);
        shell = new Shell(Display.getDefault(), SWT.NO_TRIM);
        field = new SecretField(shell);
        field.load("secret", OLD);
    }

    @After
    public void tearDown()
    {
        if (shell != null)
        {
            shell.dispose();
        }
    }

    @Test
    public void anUntouchedSecretFollowsTheAddressAndIsNotStored()
    {
        assertFalse(field.isOutdated(OLD));
        assertFalse(field.isToBeStored(OLD));
        assertTrue(field.isOutdated(NEW));
        assertFalse("it belongs to another server", field.isToBeStored(NEW));
    }

    @Test
    public void aTypedSecretIsNeverReplacedByTheStoredOne()
    {
        field.control().setText("typed");
        for (String address : new String[] { OLD, NEW })
        {
            assertFalse(field.isOutdated(address));
            assertTrue(field.isToBeStored(address));
        }
        assertEquals("typed", field.value());
    }

    @Test
    public void anEmptiedFieldRemovesOnlyTheSecretItShowed()
    {
        field.control().setText("");
        assertTrue(field.isToBeStored(OLD));
        assertFalse(field.isToBeStored(NEW));
        assertTrue("the secret of the other address is shown", field.isOutdated(NEW));
    }

    @Test
    public void theFirstSecretTypedAgainAfterAnotherWasStoredIsStoredToo()
    {
        field.control().setText("typed");
        field.stored(OLD);
        assertFalse(field.isToBeStored(OLD));
        field.control().setText("secret");
        assertTrue(field.isToBeStored(OLD));
    }

    @Test
    public void anUndoneEditIsNone()
    {
        field.control().setText("secret2");
        field.control().setText("secret");
        assertFalse(field.isEdited());
    }
}
