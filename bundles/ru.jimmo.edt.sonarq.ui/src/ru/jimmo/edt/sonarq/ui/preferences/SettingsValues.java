/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchMode;
import ru.jimmo.edt.sonarq.core.localanalysis.BslUpdateChannel;

/**
 * What the settings page shows, without the secrets.
 *
 * @param address the address of the server, not {@code null}
 * @param withoutServer whether no project of the workspace uses a server
 * @param timeoutSeconds how long to wait for the server
 * @param live whether changed modules are analysed live
 * @param channel which engine to download, not {@code null}
 * @param engine the user's own engine file, empty to download one, not {@code null}
 * @param heapGb the memory for the check of a whole project, in gigabytes
 * @param inEditor whether issues are underlined in the editors
 * @param inProblems whether issues are shown in the Problems view
 * @param inEdtProblems whether issues are shown in EDT's Configuration Problems view
 * @param refresh whether the list is refreshed in the background
 * @param refreshMinutes how often
 * @param launchMode how the analysis of a branch is started, not {@code null}
 * @param scannerPath the user's own scanner, not {@code null}
 * @param ciUrl the address that starts a pipeline, not {@code null}
 * @param extraArgs additional arguments of the scanner, not {@code null}
 */
record SettingsValues(String address, boolean withoutServer, int timeoutSeconds, boolean live,
    BslUpdateChannel channel, String engine, int heapGb, boolean inEditor, boolean inProblems,
    boolean inEdtProblems, boolean refresh, int refreshMinutes, AnalysisLaunchMode launchMode, String scannerPath,
    String ciUrl, String extraArgs)
{
    /** Rejects {@code null}. */
    SettingsValues
    {
        Objects.requireNonNull(address);
        Objects.requireNonNull(channel);
        Objects.requireNonNull(engine);
        Objects.requireNonNull(launchMode);
        Objects.requireNonNull(scannerPath);
        Objects.requireNonNull(ciUrl);
        Objects.requireNonNull(extraArgs);
    }
}
