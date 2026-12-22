/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.Text;

import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchMode;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.localanalysis.BslUpdateChannel;
import ru.jimmo.edt.sonarq.ui.Messages;

/** The widgets of the settings page. What the buttons do and where the values are kept is decided by the page. */
final class SettingsForm
{
    /** The versions of the engine in the order of the list. */
    private static final List<BslUpdateChannel> CHANNELS =
        List.of(BslUpdateChannel.STABLE, BslUpdateChannel.FIXED, BslUpdateChannel.PRERELEASE);

    private static final int MIN_TIMEOUT = 5;

    private static final int MAX_TIMEOUT = 300;

    private static final int MAX_HEAP = 64;

    private static final int MINUTES_A_DAY = 1440;

    private final ScrolledPage page;

    private final Handler handler;

    private Text address;

    private SecretField token;

    private Button test;

    private Label testResult;

    private Button withoutServer;

    private Spinner timeout;

    private Text certificate;

    private Label certificateStatus;

    private Button live;

    private ScrolledPage.Details engineDetails;

    private Combo channel;

    private Button ownEngine;

    private Text enginePath;

    private Button browse;

    private Button verify;

    private Label verifyResult;

    private Spinner heap;

    private Label engineStatus;

    private Button deleteEngine;

    private Button inEditor;

    private Button inProblems;

    private Button refresh;

    private Spinner refreshMinutes;

    private Combo launchMode;

    private Text scannerPath;

    private Text ciUrl;

    private SecretField ciSecret;

    private Text extraArgs;

    /**
     * @param parent the parent, not {@code null}
     * @param handler does what the user asks for, not {@code null}
     */
    SettingsForm(Composite parent, Handler handler)
    {
        this.handler = handler;
        page = new ScrolledPage(parent);
        createConnection();
        createLive();
        createShow();
        createLaunch();
    }

    Control control()
    {
        return page.control();
    }

    private void createConnection()
    {
        Group group = page.group(Messages.Settings_ConnectionGroup, 2);
        address = field(group, Messages.PreferencePage_ServerUrl);
        address.setMessage("https://sonar.example.com"); //$NON-NLS-1$
        address.addListener(SWT.FocusOut, _ -> handler.addressChanged());
        new Label(group, SWT.NONE).setText(Messages.PreferencePage_Token);
        token = new SecretField(group);
        token.control().setLayoutData(filled());
        ScrolledPage.hint(group, Messages.Settings_TokenHint);
        test = button(group, Messages.PreferencePage_TestConnection, handler::testConnection);
        testResult = new Label(group, SWT.WRAP);
        testResult.setLayoutData(filled());
        withoutServer = check(group, Messages.Settings_WithoutServer, this::enable);
        ScrolledPage.hint(group, Messages.Settings_WithoutServerHint);
        Composite more =
            page.new Details(group, Messages.Settings_More, Messages.Settings_Less, 2).area();
        new Label(more, SWT.NONE).setText(Messages.PreferencePage_TimeoutSeconds);
        timeout = spinner(more, MIN_TIMEOUT, MAX_TIMEOUT);
        createCertificate(more);
        button(more, Messages.StoredSecrets_Button, handler::showSecrets);
        Label secrets = new Label(more, SWT.WRAP);
        secrets.setText(Messages.StoredSecrets_ButtonHint);
        secrets.setLayoutData(filled());
    }

    /** Not switched off without a server: the engine is downloaded with it as well. */
    private void createCertificate(Composite parent)
    {
        new Label(parent, SWT.NONE).setText(Messages.Settings_CertificateFile);
        Composite row = new Composite(parent, SWT.NONE);
        GridLayout layout = new GridLayout(2, false);
        layout.marginWidth = 0;
        layout.marginHeight = 0;
        row.setLayout(layout);
        row.setLayoutData(filled());
        certificate = new Text(row, SWT.BORDER);
        certificate.setLayoutData(filled());
        certificate.addListener(SWT.FocusOut, _ -> handler.certificateChanged());
        button(row, Messages.Settings_CertificateBrowse, handler::browseCertificate);
        certificateStatus = ScrolledPage.hint(parent, Messages.Settings_CertificateHint);
    }

    private void createLive()
    {
        Group group = page.group(Messages.Settings_LiveGroup, 1);
        live = check(group, Messages.Settings_Live, () ->
        {
            // Nothing depends on it.
        });
        ScrolledPage.hint(group, Messages.Settings_LiveHint);
        engineDetails = page.new Details(group, Messages.Settings_More, Messages.Settings_Less, 4);
        Composite more = engineDetails.area();
        new Label(more, SWT.NONE).setText(Messages.SonarPrefs_BslLsUpdateChannel_Label);
        channel = new Combo(more, SWT.READ_ONLY);
        // The order of CHANNELS.
        channel.setItems(Messages.SonarPrefs_BslLsUpdateChannel_Stable, Messages.SonarPrefs_BslLsUpdateChannel_Fixed,
            Messages.SonarPrefs_BslLsUpdateChannel_Prerelease);
        channel.setLayoutData(filled(3));
        engineStatus = new Label(more, SWT.WRAP);
        engineStatus.setLayoutData(filled(2));
        deleteEngine = button(more, Messages.PreferencePage_DeleteEngine, handler::deleteEngine);
        deleteEngine.setLayoutData(new GridData(SWT.RIGHT, SWT.CENTER, false, false, 2, 1));
        ownEngine = check(more, Messages.PreferencePage_BslSource_Local, this::enable);
        new Label(more, SWT.NONE).setText(Messages.PreferencePage_BslLsPath);
        enginePath = new Text(more, SWT.BORDER);
        enginePath.setLayoutData(filled());
        enginePath.addListener(SWT.Modify, _ -> handler.validate());
        browse = button(more, Messages.PreferencePage_Browse, handler::browseEngine);
        verify = button(more, Messages.PreferencePage_BslVerify, handler::verifyEngine);
        verifyResult = ScrolledPage.hint(more, ""); //$NON-NLS-1$
        hideWhenEmpty(verifyResult);
        new Label(more, SWT.NONE).setText(Messages.PreferencePage_BslLsMaxHeap);
        heap = spinner(more, 1, MAX_HEAP);
        Label heapHint = new Label(more, SWT.WRAP);
        heapHint.setText(Messages.PreferencePage_BslLsMaxHeapHint);
        heapHint.setLayoutData(filled(ScrolledPage.columns(more)));
    }

    private void createShow()
    {
        Group group = page.group(Messages.Settings_ShowGroup, 1);
        inEditor = check(group, Messages.Settings_InEditor, this::enable);
        inProblems = check(group, Messages.PreferencePage_ShowMarkers, this::enable);
        Composite row = new Composite(group, SWT.NONE);
        GridLayout layout = new GridLayout(3, false);
        layout.marginWidth = 0;
        layout.marginHeight = 0;
        row.setLayout(layout);
        refresh = new Button(row, SWT.CHECK);
        refresh.setText(Messages.PreferencePage_AutoSync);
        refresh.addListener(SWT.Selection, _ -> enable());
        refreshMinutes = spinner(row, 1, MINUTES_A_DAY);
        new Label(row, SWT.NONE).setText(Messages.PreferencePage_AutoSyncMinutes);
    }

    private void createLaunch()
    {
        Group group = page.group(Messages.PreferencePage_LaunchGroup, 1);
        ScrolledPage.hint(group, Messages.Settings_LaunchHint);
        Composite more =
            page.new Details(group, Messages.Settings_LaunchMore, Messages.Settings_LaunchLess, 2).area();
        new Label(more, SWT.NONE).setText(Messages.PreferencePage_LaunchMode);
        launchMode = new Combo(more, SWT.READ_ONLY);
        // The order of AnalysisLaunchMode.
        launchMode.setItems(Messages.PreferencePage_Mode_LocalAuto, Messages.PreferencePage_Mode_LocalPath,
            Messages.PreferencePage_Mode_CiTrigger);
        launchMode.setLayoutData(filled());
        launchMode.addListener(SWT.Selection, _ -> enable());
        scannerPath = field(more, Messages.PreferencePage_ScannerPath);
        extraArgs = field(more, Messages.PreferencePage_ExtraArgs);
        ciUrl = field(more, Messages.PreferencePage_CiUrl);
        ciUrl.addListener(SWT.FocusOut, _ -> handler.ciAddressChanged());
        new Label(more, SWT.NONE).setText(Messages.PreferencePage_CiSecret);
        ciSecret = new SecretField(more);
        ciSecret.control().setLayoutData(filled());
    }

    private static Text field(Composite parent, String label)
    {
        new Label(parent, SWT.NONE).setText(label);
        Text text = new Text(parent, SWT.BORDER);
        text.setLayoutData(filled());
        return text;
    }

    private static Button button(Composite parent, String text, Runnable action)
    {
        Button button = new Button(parent, SWT.PUSH);
        button.setText(text);
        button.addListener(SWT.Selection, _ -> action.run());
        return button;
    }

    private static Button check(Composite parent, String text, Runnable action)
    {
        Button button = new Button(parent, SWT.CHECK);
        button.setText(text);
        button.setLayoutData(filled(ScrolledPage.columns(parent)));
        button.addListener(SWT.Selection, _ -> action.run());
        return button;
    }

    private static Spinner spinner(Composite parent, int minimum, int maximum)
    {
        Spinner spinner = new Spinner(parent, SWT.BORDER);
        spinner.setMinimum(minimum);
        spinner.setMaximum(maximum);
        spinner.setLayoutData(new GridData(SWT.LEFT, SWT.CENTER, false, false));
        return spinner;
    }

    private static GridData filled()
    {
        return filled(1);
    }

    private static GridData filled(int span)
    {
        return new GridData(SWT.FILL, SWT.CENTER, true, false, span, 1);
    }

    /** Switches off what has no effect with the present choices. */
    private void enable()
    {
        boolean server = !withoutServer.getSelection();
        for (Control control : new Control[] { address, token.control(), test, testResult })
        {
            control.setEnabled(server);
        }
        boolean own = ownEngine.getSelection();
        for (Control control : new Control[] { enginePath, browse, verify, verifyResult })
        {
            control.setEnabled(own);
        }
        channel.setEnabled(!own);
        refresh.setEnabled(server);
        refreshMinutes.setEnabled(server && refresh.getSelection());
        AnalysisLaunchMode mode = mode();
        scannerPath.setEnabled(mode == AnalysisLaunchMode.LOCAL_PATH);
        extraArgs.setEnabled(mode != AnalysisLaunchMode.CI_TRIGGER);
        ciUrl.setEnabled(mode == AnalysisLaunchMode.CI_TRIGGER);
        ciSecret.control().setEnabled(mode == AnalysisLaunchMode.CI_TRIGGER);
        handler.validate();
    }

    private AnalysisLaunchMode mode()
    {
        return AnalysisLaunchMode.values()[Math.max(0, launchMode.getSelectionIndex())];
    }

    /**
     * @param values what to show, not {@code null}
     */
    void show(SettingsValues values)
    {
        address.setText(values.address());
        withoutServer.setSelection(values.withoutServer());
        timeout.setSelection(values.timeoutSeconds());
        certificate.setText(values.certificateFile());
        live.setSelection(values.live());
        channel.select(CHANNELS.indexOf(values.channel()));
        ownEngine.setSelection(!values.engine().isBlank());
        enginePath.setText(values.engine());
        heap.setSelection(values.heapGb());
        inEditor.setSelection(values.inEditor());
        inProblems.setSelection(values.inProblems());
        refresh.setSelection(values.refresh());
        refreshMinutes.setSelection(values.refreshMinutes());
        launchMode.select(values.launchMode().ordinal());
        scannerPath.setText(values.scannerPath());
        ciUrl.setText(values.ciUrl());
        extraArgs.setText(values.extraArgs());
        enable();
    }

    /**
     * @return what the user entered, never {@code null}
     */
    SettingsValues values()
    {
        return new SettingsValues(address(), withoutServer.getSelection(), timeout.getSelection(),
            certificateFile(), live.getSelection(), CHANNELS.get(channel.getSelectionIndex()),
            ownEngine.getSelection() ? enginePath.getText().trim() : "", heap.getSelection(), //$NON-NLS-1$
            inEditor.getSelection(), inProblems.getSelection(), refresh.getSelection(),
            refreshMinutes.getSelection(), mode(), scannerPath.getText().trim(), ciAddress(),
            extraArgs.getText().trim());
    }

    String address()
    {
        return address.getText().trim();
    }

    String ciAddress()
    {
        return ciUrl.getText().trim();
    }

    SecretField token()
    {
        return token;
    }

    SecretField ciSecret()
    {
        return ciSecret;
    }

    int timeoutSeconds()
    {
        return timeout.getSelection();
    }

    String certificateFile()
    {
        return certificate.getText().trim();
    }

    void setCertificateFile(String path)
    {
        certificate.setText(path);
    }

    /**
     * @param file the file the text is about; it is dropped when the user has entered another one meanwhile, not
     *     {@code null}
     * @param text what is in the file, not {@code null}
     */
    void showCertificate(String file, String text)
    {
        if (file.equals(certificateFile()))
        {
            show(certificateStatus, file.isEmpty() ? Messages.Settings_CertificateHint : text, null);
        }
    }

    /** Whether the user wants an engine of his own, even if the path is still empty. */
    boolean isOwnEngine()
    {
        return ownEngine.getSelection();
    }

    String enginePath()
    {
        return enginePath.getText().trim();
    }

    void setEnginePath(String path)
    {
        enginePath.setText(path);
    }

    void showTestResult(String text, String details)
    {
        show(testResult, text, details);
    }

    /**
     * Shows what a server answered, unless the user has entered another one meanwhile: then nothing is known about it.
     *
     * @param tested the connection that was tested, not {@code null}
     * @param text the result, not {@code null}
     * @param details the tooltip, or {@code null}
     */
    void showTestResult(SonarConnection tested, String text, String details)
    {
        boolean current = tested.equals(connection());
        show(testResult, current ? text : "", current ? details : null); //$NON-NLS-1$
    }

    /**
     * @return the connection as it is entered now, never {@code null}
     */
    SonarConnection connection()
    {
        return SonarConnection.of(address(), token().value(), timeoutSeconds());
    }

    void showVerifyResult(String text)
    {
        show(verifyResult, text, null);
    }

    /**
     * @param text whether an engine is installed, not {@code null}
     * @param installed whether there is one to delete
     */
    void showEngine(String text, boolean installed)
    {
        deleteEngine.setEnabled(installed);
        show(engineStatus, text, null);
    }

    private void show(Label label, String text, String tooltip)
    {
        if (!label.isDisposed())
        {
            label.setText(text.replace("&", "&&")); //$NON-NLS-1$ //$NON-NLS-2$
            label.setToolTipText(tooltip);
            if (label == verifyResult)
            {
                hideWhenEmpty(label);
            }
            page.reflow();
        }
    }

    /** An empty label would leave a gap in its row. */
    private static void hideWhenEmpty(Label label)
    {
        boolean empty = label.getText().isEmpty();
        label.setVisible(!empty);
        ((GridData)label.getLayoutData()).exclude = empty;
    }

    /** Shows the engine settings that are hidden at first. */
    void showEngineDetails()
    {
        engineDetails.show(true);
    }

    /**
     * Puts the cursor into a field when the dialog is open. Somebody who comes to enter a server wants to use one, and
     * the engine file has to be shown first.
     *
     * @param field the field, not {@code null}
     */
    void focus(SettingsField field)
    {
        if (field == SettingsField.ENGINE)
        {
            showEngineDetails();
        }
        else
        {
            withoutServer.setSelection(false);
            enable();
        }
        Text wanted = switch (field)
        {
            case ADDRESS -> address;
            case TOKEN -> token.control();
            case ENGINE -> enginePath;
        };
        wanted.getDisplay().asyncExec(() ->
        {
            if (!wanted.isDisposed())
            {
                wanted.setFocus();
                wanted.selectAll();
            }
        });
    }

    /** What the page does for its widgets. */
    interface Handler
    {
        /** The user has left the field with the address of the server. */
        void addressChanged();

        /** The user has left the field with the address of the pipeline. */
        void ciAddressChanged();

        /** Lets the user choose a certificate file. */
        void browseCertificate();

        /** The certificate file may be another one. */
        void certificateChanged();

        /** Asks the server whether it accepts what is entered. */
        void testConnection();

        /** Opens the list of the stored secrets. */
        void showSecrets();

        /** Lets the user choose an engine file. */
        void browseEngine();

        /** Tries the engine file. */
        void verifyEngine();

        /** Deletes the downloaded engine. */
        void deleteEngine();

        /** Something was changed that may be wrong. */
        void validate();
    }
}
