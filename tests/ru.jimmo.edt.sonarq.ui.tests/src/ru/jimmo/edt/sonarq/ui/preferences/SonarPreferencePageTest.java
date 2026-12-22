/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.osgi.service.prefs.Preferences;

import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.Pictures;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.settings.MemorySecrets;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.SecureTokenStore;

/**
 * Tests for {@link SonarPreferencePage}: which secret goes to which address. The tests set the texts of the fields, so
 * no field loses the focus, as when the user presses Enter. Needs a display.
 */
public class SonarPreferencePageTest
{
    private static final String OLD = "https://old.example.com";

    private static final String NEW = "https://new.example.com";

    private static final String CI_OLD = "https://ci-old.example.com";

    private static final String CI_NEW = "https://ci-new.example.com";

    private final Preferences node = InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);

    private final MemorySecrets secrets = new MemorySecrets();

    private final SecureTokenStore store = secrets.store();

    private Shell shell;

    private SonarPreferencePage page;

    @Before
    public void setUp() throws Exception
    {
        Assume.assumeTrue("needs a virtual display",
            System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY") != null);
        node.put(PreferenceConstants.PREF_SERVER_URL, OLD);
        node.put(PreferenceConstants.PREF_CI_URL, CI_OLD);
        store.saveToken(OLD, "old-token");
        store.saveCiSecret(CI_OLD, "old-secret");
    }

    @After
    public void tearDown() throws Exception
    {
        node.clear();
        node.flush();
        if (shell != null)
        {
            shell.dispose();
        }
    }

    private void open()
    {
        shell = new Shell(Display.getDefault(), SWT.NO_TRIM);
        shell.setLayout(new FillLayout());
        page = new SonarPreferencePage(store);
        page.init(null);
        page.createControl(shell);
    }

    private static Text field(Composite parent, String label)
    {
        Control[] children = parent.getChildren();
        for (int i = 0; i < children.length; i++)
        {
            if (children[i] instanceof Label found && found.getText().equals(label)
                && children[i + 1] instanceof Text text)
            {
                return text;
            }
            Text inside = children[i] instanceof Composite composite ? field(composite, label) : null;
            if (inside != null)
            {
                return inside;
            }
        }
        return null;
    }

    private static Button button(Composite parent, String label)
    {
        for (Control child : parent.getChildren())
        {
            if (child instanceof Button button && button.getText().equals(label))
            {
                return button;
            }
            Button inside = child instanceof Composite composite ? button(composite, label) : null;
            if (inside != null)
            {
                return inside;
            }
        }
        return null;
    }

    private void type(String label, String text)
    {
        field((Composite)page.getControl(), label).setText(text);
    }

    private void typeAddresses()
    {
        type(Messages.PreferencePage_ServerUrl, NEW);
        type(Messages.PreferencePage_CiUrl, CI_NEW);
    }

    private void typeSecrets(String token, String ciSecret)
    {
        type(Messages.PreferencePage_Token, token);
        type(Messages.PreferencePage_CiSecret, ciSecret);
    }

    private void assertStored(String token, String ciSecret, String newToken, String newCiSecret)
    {
        assertEquals(token, store.loadToken(OLD));
        assertEquals(ciSecret, store.loadCiSecret(CI_OLD));
        assertEquals(newToken, store.loadToken(NEW));
        assertEquals(newCiSecret, store.loadCiSecret(CI_NEW));
    }

    @Test
    public void secretsThatCannotBeReadStayStored()
    {
        secrets.setLocked(true);
        open();
        assertTrue(page.performOk());
        secrets.setLocked(false);
        assertStored("old-token", "old-secret", "", "");
    }

    @Test
    public void anotherAddressDoesNotGetTheSecretsOfTheOldOne()
    {
        open();
        typeAddresses();
        assertTrue(page.performOk());
        assertEquals(NEW, node.get(PreferenceConstants.PREF_SERVER_URL, ""));
        assertStored("old-token", "old-secret", "", "");
    }

    @Test
    public void typedSecretsAreStoredForTheNewAddress()
    {
        open();
        typeSecrets("new-token", "new-secret");
        typeAddresses();
        assertTrue(page.performOk());
        assertStored("old-token", "old-secret", "new-token", "new-secret");
    }

    @Test
    public void emptiedFieldsRemoveTheSecrets()
    {
        open();
        typeSecrets("", "");
        assertTrue(page.performOk());
        assertStored("", "", "", "");
    }

    @Test
    public void theConnectionTestSendsNoTokenOfAnotherServer() throws Exception
    {
        try (StubSonarServer server = new StubSonarServer())
        {
            server.respond("/api/server/version", 200, "2026.3");
            server.respond("/api/authentication/validate", 200, "{\"valid\":true}");
            store.saveToken(server.url(), "its-own-token");
            open();
            type(Messages.PreferencePage_ServerUrl, server.url());
            button((Composite)page.getControl(), Messages.PreferencePage_TestConnection)
                .notifyListeners(SWT.Selection, new Event());
            assertEquals("its-own-token", field((Composite)page.getControl(), Messages.PreferencePage_Token).getText());
            for (int i = 0; i < 100 && server.requests().size() < 2; i++)
            {
                Pictures.settle(shell.getDisplay(), 100);
            }
            assertFalse("asked", server.authHeaders().isEmpty());
            String basic = Base64.getEncoder().encodeToString("old-token:".getBytes(StandardCharsets.UTF_8));
            for (String header : server.authHeaders())
            {
                assertFalse("the token of the old server", header.contains(basic) || header.contains("old-token"));
            }
        }
    }
}
