/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.nio.file.Path;
import java.util.Map;

/**
 * What one run of the scanner gets for its connections.
 *
 * @param variables the environment variables, not {@code null}
 * @param trustStore the file with the additional certificates, only for this run and to be deleted after it, or
 *     {@code null} when there is none
 */
public record ScannerEnvironment(Map<String, String> variables, Path trustStore)
{
    /** Gives only the names of the variables, because their values include the password of the proxy. */
    @Override
    public String toString()
    {
        return "ScannerEnvironment " + variables.keySet(); //$NON-NLS-1$
    }
}
