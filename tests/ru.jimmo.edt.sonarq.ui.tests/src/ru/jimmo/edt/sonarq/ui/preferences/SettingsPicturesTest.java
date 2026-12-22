/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchMode;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.localanalysis.BslUpdateChannel;
import ru.jimmo.edt.sonarq.ui.Pictures;
import ru.jimmo.edt.sonarq.ui.issues.RussianTexts;

/** Draws the settings pages, see {@link Pictures}, and checks what depends on the widgets. Needs a display. */
public class SettingsPicturesTest
{
    private static final SettingsValues VALUES = new SettingsValues("https://sonar.example.com", false, 30,
        "/etc/ssl/company-ca.crt", true, BslUpdateChannel.STABLE, "", 4, true, true, true, 15,
        AnalysisLaunchMode.LOCAL_AUTO, "", "", "");

    private RussianTexts russian;

    private Shell shell;

    @Before
    public void setUp()
    {
        Assume.assumeTrue("needs a virtual display",
            System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY") != null);
        russian = new RussianTexts();
        shell = new Shell(Display.getDefault(), SWT.NO_TRIM);
        shell.setLayout(new FillLayout());
    }

    @After
    public void tearDown()
    {
        if (russian != null)
        {
            shell.dispose();
            russian.close();
        }
    }

    private void shoot(String name, int width, int height) throws IOException
    {
        shell.setBounds(0, 0, width, height);
        shell.open();
        Pictures.settle(shell.getDisplay(), 500);
        Pictures.save(shell, name);
    }

    private SettingsForm form()
    {
        SettingsForm form = new SettingsForm(shell, new NoHandler());
        form.show(VALUES);
        form.token().load("secret", VALUES.address());
        form.showEngine("Скачан движок версии 1.0.7", true);
        form.showCertificate(VALUES.certificateFile(),
            "Сертификат \"Example Company Root CA\", действует до 14 мая 2031 г.");
        return form;
    }

    private static List<Link> links(Composite parent)
    {
        List<Link> links = new ArrayList<>();
        for (Control child : parent.getChildren())
        {
            if (child instanceof Link link)
            {
                links.add(link);
            }
            else if (child instanceof Composite composite)
            {
                links.addAll(links(composite));
            }
        }
        return links;
    }

    @Test
    public void settings() throws IOException
    {
        SettingsForm form = form();
        form.showTestResult("Ошибка соединения: Сервер не принимает токен; создайте новый в SonarQube "
            + "(My Account > Security) и укажите его в разделе Настройки > SonarQube", null);
        shoot("60-settings-default", 620, 520);
        shoot("61-settings-900", 900, 640);
        links((Composite)form.control()).forEach(link -> link.notifyListeners(SWT.Selection, new Event()));
        shoot("62-settings-everything", 900, 1100);
        assertEquals("nothing was changed by showing it", VALUES, form.values());
    }

    private static boolean shows(Composite parent, String text)
    {
        for (Control child : parent.getChildren())
        {
            if (child instanceof Label label && label.getText().equals(text)
                || child instanceof Composite composite && shows(composite, text))
            {
                return true;
            }
        }
        return false;
    }

    @Test
    public void theAnswerOfAServerIsNotShownForAnotherAddress()
    {
        SettingsForm form = form();
        SonarConnection tested = form.connection();
        form.showTestResult(tested, "Соединение есть", null);
        assertTrue(shows((Composite)form.control(), "Соединение есть"));
        form.token().load("another", VALUES.address());
        form.showTestResult(tested, "Соединение есть", null);
        assertFalse(shows((Composite)form.control(), "Соединение есть"));
    }

    @Test
    public void settingsWithoutAServer() throws IOException
    {
        SettingsForm form = form();
        SettingsValues alone = new SettingsValues("", true, 30, "", true, BslUpdateChannel.FIXED, "/opt/bsl", 8,
            false, false, false, 5, AnalysisLaunchMode.CI_TRIGGER, "", "https://ci.example.com", "-X");
        form.show(alone);
        assertEquals(alone, form.values());
        form.showEngineDetails();
        shoot("63-settings-without-server", 620, 760);
        form.focus(SettingsField.ADDRESS);
        assertFalse("who comes for the address wants a server", form.values().withoutServer());
    }

    @Test
    public void whoComesForTheEngineFileSeesIt()
    {
        SettingsForm form = new SettingsForm(shell, new NoHandler());
        form.show(new SettingsValues("", true, 30, "", true, BslUpdateChannel.FIXED, "/opt/bsl", 8, false, false,
            false, 5, AnalysisLaunchMode.LOCAL_AUTO, "", "", ""));
        shell.setBounds(0, 0, 900, 640);
        shell.open();
        form.focus(SettingsField.ENGINE);
        Pictures.settle(shell.getDisplay(), 500);
        assertTrue("the choice of the server is left alone", form.values().withoutServer());
        assertTrue(showsField((Composite)form.control(), "/opt/bsl"));
    }

    private static boolean showsField(Composite parent, String text)
    {
        for (Control child : parent.getChildren())
        {
            if (child instanceof Text field && field.getText().equals(text) && field.isVisible()
                || child instanceof Composite composite && showsField(composite, text))
            {
                return true;
            }
        }
        return false;
    }

    @Test
    public void propertyPage() throws Exception
    {
        IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject("settings-pictures-test");
        project.create(null);
        project.open(null);
        try
        {
            SonarProjectPropertyPage page = new SonarProjectPropertyPage();
            page.setElement(project);
            page.createControl(shell);
            shoot("64-project-default", 620, 460);
            links((Composite)page.getControl()).forEach(link -> link.notifyListeners(SWT.Selection, new Event()));
            shoot("65-project-scope", 900, 640);
            assertTrue(page.performOk());
            assertFalse("nothing is written without a change",
                project.getFile(".settings/ru.jimmo.edt.sonarq.ui.prefs").getLocation().toFile().exists());
            page.dispose();
        }
        finally
        {
            project.delete(true, true, null);
        }
    }

    /** Does nothing. */
    private static final class NoHandler implements SettingsForm.Handler
    {
        @Override
        public void addressChanged()
        {
            // Not needed here.
        }

        @Override
        public void ciAddressChanged()
        {
            // Not needed here.
        }

        @Override
        public void browseCertificate()
        {
            // Not needed here.
        }

        @Override
        public void certificateChanged()
        {
            // Not needed here.
        }

        @Override
        public void testConnection()
        {
            // Not needed here.
        }

        @Override
        public void showSecrets()
        {
            // Not needed here.
        }

        @Override
        public void browseEngine()
        {
            // Not needed here.
        }

        @Override
        public void verifyEngine()
        {
            // Not needed here.
        }

        @Override
        public void deleteEngine()
        {
            // Not needed here.
        }

        @Override
        public void validate()
        {
            // Not needed here.
        }
    }
}
