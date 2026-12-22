/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.analysis;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.core.runtime.Platform;

/**
 * A fully assembled SonarScanner CLI invocation. To be closed when the process has ended or was not started.
 *
 * @param command the command line starting with the scanner executable, never {@code null}
 * @param environment extra environment variables for the process, never {@code null}
 * @param directory the working directory to run the scanner in, never {@code null}
 * @param trustStore the file with certificates made for this run, or {@code null} when there is none
 */
public record ScannerLaunch(List<String> command, Map<String, String> environment, Path directory, Path trustStore)
    implements AutoCloseable
{
    /** Gives only the names of the variables, because their values include the token and the password of the proxy. */
    @Override
    public String toString()
    {
        return "ScannerLaunch " + environment.keySet(); //$NON-NLS-1$
    }

    /** Deletes the file with the certificates. */
    @Override
    public void close()
    {
        if (trustStore == null)
        {
            return;
        }
        try
        {
            Files.deleteIfExists(trustStore);
        }
        catch (IOException e)
        {
            // On Windows a process that is still ending may hold it.
            trustStore.toFile().deleteOnExit();
            Platform.getLog(ScannerLaunch.class)
                .warn("Cannot delete " + trustStore + " before EDT ends", e); //$NON-NLS-1$ //$NON-NLS-2$
        }
    }
}
