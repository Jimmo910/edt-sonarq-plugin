/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.equinox.security.storage.StorageException;
import org.eclipse.jface.action.LegacyActionTools;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.preference.PreferencePage;
import org.eclipse.jface.window.Window;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.osgi.service.prefs.BackingStoreException;

import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchConfig;
import ru.jimmo.edt.sonarq.core.analysis.ConsoleText;
import ru.jimmo.edt.sonarq.core.analysis.ProcessOutput;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.localanalysis.BslServerInstaller;
import ru.jimmo.edt.sonarq.core.net.Network;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.session.SessionManager;
import ru.jimmo.edt.sonarq.ui.settings.AnalysisLaunchConfigFactory;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.SecureTokenStore;
import ru.jimmo.edt.sonarq.ui.settings.ServerlessWork;

/**
 * The settings of the workspace: the server, the live analysis, where issues are shown and how an analysis is started.
 * {@link SettingsForm} has the widgets.
 */
public class SonarPreferencePage extends PreferencePage implements IWorkbenchPreferencePage
{
    /** How long to wait for the answer of a tried engine. */
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(30);

    private final ConnectionTests tests =
        new ConnectionTests(test -> inBackground(Messages.PreferencePage_TestConnection, test), this::inForm);

    private final SecureTokenStore secrets;

    private SettingsForm form;

    /** Creates the page over the secure storage of the platform. */
    public SonarPreferencePage()
    {
        this(new SecureTokenStore());
    }

    /**
     * @param secrets keeps the token and the CI secret, not {@code null}
     */
    SonarPreferencePage(SecureTokenStore secrets)
    {
        this.secrets = secrets;
    }

    @Override
    public void init(IWorkbench workbench)
    {
        noDefaultAndApplyButton();
    }

    @Override
    protected Control createContents(Composite parent)
    {
        form = new SettingsForm(parent, new FormHandler());
        SettingsValues values = load();
        form.show(values);
        form.token().load(secrets.loadToken(values.address()), values.address());
        form.ciSecret().load(secrets.loadCiSecret(values.ciUrl()), values.ciUrl());
        if (!values.engine().isEmpty())
        {
            form.showEngineDetails();
        }
        showEngine();
        if (!values.certificateFile().isEmpty())
        {
            checkCertificate();
        }
        return form.control();
    }

    /**
     * Puts the cursor into the field somebody was sent here for.
     *
     * @param data a {@link SettingsField}; anything else is ignored
     */
    @Override
    public void applyData(Object data)
    {
        if (data instanceof SettingsField field && form != null)
        {
            form.focus(field);
        }
    }

    private static SettingsValues load()
    {
        AnalysisLaunchConfig launch = new AnalysisLaunchConfigFactory().create();
        return new SettingsValues(string(PreferenceConstants.PREF_SERVER_URL).trim(), new ServerlessWork().isForAll(),
            number(PreferenceConstants.PREF_TIMEOUT_SECONDS, PreferenceConstants.DEFAULT_TIMEOUT_SECONDS),
            string(PreferenceConstants.PREF_CERTIFICATE_FILE).trim(), flag(PreferenceConstants.PREF_LIVE_ANALYSIS),
            PreferenceConstants.channelFromPreference(string(PreferenceConstants.PREF_BSL_LS_UPDATE_CHANNEL)),
            string(PreferenceConstants.PREF_BSL_LS_PATH).trim(),
            number(PreferenceConstants.PREF_BSL_LS_MAX_HEAP_GB, PreferenceConstants.DEFAULT_BSL_LS_MAX_HEAP_GB),
            flag(PreferenceConstants.PREF_SHOW_IN_EDITOR), flag(PreferenceConstants.PREF_SHOW_MARKERS),
            flag(PreferenceConstants.PREF_AUTO_SYNC),
            number(PreferenceConstants.PREF_AUTO_SYNC_MINUTES, PreferenceConstants.DEFAULT_AUTO_SYNC_MINUTES),
            launch.mode(), launch.scannerPath(), launch.ciUrl().trim(), launch.extraArgs());
    }

    private static String string(String key)
    {
        return Platform.getPreferencesService().getString(SonarqPlugin.PLUGIN_ID, key, "", null); //$NON-NLS-1$
    }

    private static int number(String key, int otherwise)
    {
        return Platform.getPreferencesService().getInt(SonarqPlugin.PLUGIN_ID, key, otherwise, null);
    }

    /** All switches of the page are on by default. */
    private static boolean flag(String key)
    {
        return Platform.getPreferencesService().getBoolean(SonarqPlugin.PLUGIN_ID, key, true, null);
    }

    @Override
    public boolean performOk()
    {
        SettingsValues values = form.values();
        boolean firstServer = string(PreferenceConstants.PREF_SERVER_URL).isBlank() && !values.address().isEmpty();
        try
        {
            store(InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID), values);
            if (form.token().isToBeStored(values.address()))
            {
                secrets.saveToken(values.address(), form.token().value());
                form.token().stored(values.address());
            }
            if (form.ciSecret().isToBeStored(values.ciUrl()))
            {
                secrets.saveCiSecret(values.ciUrl(), form.ciSecret().value());
                form.ciSecret().stored(values.ciUrl());
            }
        }
        catch (BackingStoreException | StorageException | IOException e)
        {
            SonarqPlugin.getInstance().getLog().error(e.getMessage(), e);
            setErrorMessage(e.getMessage());
            return false;
        }
        if (firstServer && !values.withoutServer())
        {
            new ServerlessWork().forgetProjects();
        }
        // A new token alone changes no preference, so nobody else would tell.
        SessionManager.getInstance().ifPresent(SessionManager::settingsChanged);
        return true;
    }

    private static void store(IEclipsePreferences node, SettingsValues values) throws BackingStoreException
    {
        node.put(PreferenceConstants.PREF_SERVER_URL, values.address());
        node.putBoolean(PreferenceConstants.PREF_WITHOUT_SERVER, values.withoutServer());
        node.putInt(PreferenceConstants.PREF_TIMEOUT_SECONDS, values.timeoutSeconds());
        node.put(PreferenceConstants.PREF_CERTIFICATE_FILE, values.certificateFile());
        node.putBoolean(PreferenceConstants.PREF_LIVE_ANALYSIS, values.live());
        node.put(PreferenceConstants.PREF_BSL_LS_UPDATE_CHANNEL,
            PreferenceConstants.preferenceOf(values.channel()));
        node.put(PreferenceConstants.PREF_BSL_LS_PATH, values.engine());
        node.putInt(PreferenceConstants.PREF_BSL_LS_MAX_HEAP_GB, values.heapGb());
        node.putBoolean(PreferenceConstants.PREF_SHOW_IN_EDITOR, values.inEditor());
        node.putBoolean(PreferenceConstants.PREF_SHOW_MARKERS, values.inProblems());
        node.putBoolean(PreferenceConstants.PREF_AUTO_SYNC, values.refresh());
        node.putInt(PreferenceConstants.PREF_AUTO_SYNC_MINUTES, values.refreshMinutes());
        node.put(PreferenceConstants.PREF_LAUNCH_MODE, values.launchMode().name());
        node.put(PreferenceConstants.PREF_SCANNER_PATH, values.scannerPath());
        node.put(PreferenceConstants.PREF_CI_URL, values.ciUrl());
        node.put(PreferenceConstants.PREF_EXTRA_ARGS, values.extraArgs());
        node.flush();
    }

    private static Path stateFolder()
    {
        return Path.of(SonarqPlugin.getInstance().getStateLocation().toOSString());
    }

    private void showEngine()
    {
        Optional<String> version = BslServerInstaller.installedVersion(stateFolder());
        form.showEngine(version.isPresent()
            ? NLS.bind(Messages.SonarPrefs_BslEngine_InstalledVersion, version.get())
            : Messages.PreferencePage_EngineNotInstalled, version.isPresent());
    }

    private void checkCertificate()
    {
        String file = form.certificateFile();
        if (file.isEmpty())
        {
            form.showCertificate(file, ""); //$NON-NLS-1$
            return;
        }
        inBackground(Messages.Settings_CertificateFile, _ ->
        {
            String text = CertificateCheck.describe(file);
            inForm(() -> form.showCertificate(file, text));
        });
    }

    private static boolean isFile(String path)
    {
        try
        {
            return !path.isEmpty() && Files.isRegularFile(Path.of(path));
        }
        catch (InvalidPathException e)
        {
            return false;
        }
    }

    /**
     * Runs a file with {@code --version} and tells whether the output looks like that of the language server.
     *
     * @param path the file, not {@code null}
     * @return the result in words, never {@code null}
     */
    private static String probeBslExecutable(String path)
    {
        try
        {
            Process process = new ProcessBuilder(path, "--version").redirectErrorStream(true).start(); //$NON-NLS-1$
            Optional<String> captured =
                ProcessOutput.awaitMergedOutput(process, PROBE_TIMEOUT, ConsoleText.consoleCharset());
            if (captured.isEmpty())
            {
                return NLS.bind(Messages.PreferencePage_BslVerifyFail, "timeout"); //$NON-NLS-1$
            }
            String output = captured.get();
            // The native launcher prints JVM warnings first; prefer the "version: ..." line for display.
            String display = output.lines().map(String::trim)
                .filter(line -> line.toLowerCase(Locale.ROOT).startsWith("version")) //$NON-NLS-1$
                .findFirst()
                .orElseGet(() -> output.lines().map(String::trim)
                    .filter(line -> !line.isEmpty()).findFirst().orElse("")); //$NON-NLS-1$
            if (output.toLowerCase(Locale.ROOT).contains("bsl")) //$NON-NLS-1$
            {
                return NLS.bind(Messages.PreferencePage_BslVerifyOk, display);
            }
            return NLS.bind(Messages.PreferencePage_BslVerifyFail, display);
        }
        catch (IOException e)
        {
            return NLS.bind(Messages.PreferencePage_BslVerifyFail, e.getMessage());
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            return NLS.bind(Messages.PreferencePage_BslVerifyFail, e.getMessage());
        }
    }

    /** The folder may change while it is being deleted, which makes the walk fail with an unchecked exception. */
    private static boolean tryToDeleteEngine()
    {
        try
        {
            BslServerInstaller.deleteServer(stateFolder(),
                () -> SessionManager.getInstance().ifPresent(SessionManager::stopDownloadedEngines));
            return true;
        }
        catch (IOException | UncheckedIOException e)
        {
            SonarqPlugin.getInstance().getLog().error(e.getMessage(), e);
            return false;
        }
    }

    private void inBackground(String name, Consumer<IProgressMonitor> work)
    {
        Job job = Job.create(LegacyActionTools.removeMnemonics(name), monitor ->
        {
            work.accept(monitor);
        });
        job.setSystem(true);
        job.schedule();
    }

    private void inForm(Runnable update)
    {
        Control control = form.control();
        Display.getDefault().asyncExec(() ->
        {
            if (!control.isDisposed())
            {
                update.run();
            }
        });
    }

    /** Does what the buttons ask for. */
    private final class FormHandler implements SettingsForm.Handler
    {
        @Override
        public void addressChanged()
        {
            String address = form.address();
            if (form.token().isOutdated(address))
            {
                form.token().load(secrets.loadToken(address), address);
            }
        }

        @Override
        public void ciAddressChanged()
        {
            String address = form.ciAddress();
            if (form.ciSecret().isOutdated(address))
            {
                form.ciSecret().load(secrets.loadCiSecret(address), address);
            }
        }

        @Override
        public void browseCertificate()
        {
            FileDialog dialog = new FileDialog(getShell(), SWT.OPEN);
            dialog.setFilterExtensions(new String[] { "*.pem;*.crt;*.cer", "*.*" }); //$NON-NLS-1$ //$NON-NLS-2$
            dialog.setFilterNames(
                new String[] { Messages.Settings_CertificateFilter, Messages.PreferencePage_BslFilter_All });
            String selected = dialog.open();
            if (selected != null)
            {
                form.setCertificateFile(selected);
                checkCertificate();
            }
        }

        @Override
        public void certificateChanged()
        {
            checkCertificate();
        }

        @Override
        public void testConnection()
        {
            // A click on a button does not always take the focus out of the address field.
            addressChanged();
            SonarConnection connection = form.connection();
            String certificateFile = form.certificateFile();
            Network network = Network.current().withCertificateFile(certificateFile);
            form.showTestResult(Messages.RulePanel_Loading, null);
            tests.start(monitor -> ConnectionCheck.run(connection, network, monitor), outcome ->
            {
                boolean current = certificateFile.equals(form.certificateFile());
                form.showTestResult(connection, current ? outcome.text() : "", //$NON-NLS-1$
                    current ? outcome.details() : null);
            });
        }

        /** The dialog may have removed the very secret a field shows; OK would store it again. */
        @Override
        public void showSecrets()
        {
            StoredSecretsDialog dialog =
                new StoredSecretsDialog(getShell(), secrets, List.of(form.address(), form.ciAddress()));
            if (dialog.open() != Window.OK || !dialog.removedAny())
            {
                return;
            }
            if (!form.token().isEdited())
            {
                form.token().load(secrets.loadToken(form.address()), form.address());
            }
            if (!form.ciSecret().isEdited())
            {
                form.ciSecret().load(secrets.loadCiSecret(form.ciAddress()), form.ciAddress());
            }
        }

        @Override
        public void browseEngine()
        {
            FileDialog dialog = new FileDialog(getShell(), SWT.OPEN);
            dialog.setFilterExtensions(new String[] { "*.*", "*.exe;*.bat" }); //$NON-NLS-1$ //$NON-NLS-2$
            dialog.setFilterNames(new String[] { Messages.PreferencePage_BslFilter_All,
                Messages.PreferencePage_BslFilter_Executables });
            String selected = dialog.open();
            if (selected != null)
            {
                form.setEnginePath(selected);
            }
        }

        @Override
        public void verifyEngine()
        {
            String path = form.enginePath();
            form.showVerifyResult(Messages.RulePanel_Loading);
            inBackground(Messages.PreferencePage_BslVerify, monitor ->
            {
                String result = probeBslExecutable(path);
                inForm(() -> form.showVerifyResult(result));
            });
        }

        @Override
        public void deleteEngine()
        {
            if (MessageDialog.openConfirm(getShell(), Messages.PreferencePage_DeleteEngineTitle,
                Messages.PreferencePage_DeleteEngineConfirm))
            {
                form.showEngine(Messages.PreferencePage_DeletingEngine, false);
                inBackground(Messages.PreferencePage_DeleteEngineTitle, _ -> finishDeletion(tryToDeleteEngine()));
            }
        }

        private void finishDeletion(boolean deleted)
        {
            inForm(() ->
            {
                showEngine();
                if (!deleted)
                {
                    MessageDialog.openError(getShell(), Messages.PreferencePage_DeleteEngineTitle,
                        Messages.PreferencePage_DeleteEngineFailed);
                }
            });
        }

        @Override
        public void validate()
        {
            if (form == null)
            {
                return;
            }
            boolean invalid = form.isOwnEngine() && !isFile(form.enginePath());
            setErrorMessage(invalid ? Messages.PreferencePage_BslPathRequired : null);
            setValid(!invalid);
        }
    }
}
