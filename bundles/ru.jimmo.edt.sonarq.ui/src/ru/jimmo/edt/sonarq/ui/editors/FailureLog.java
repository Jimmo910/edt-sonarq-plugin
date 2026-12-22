/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.eclipse.core.runtime.Platform;

/**
 * Logs failures of the additions to the editor, each kind once: a hover that fails would otherwise fill the log with
 * every move of the mouse.
 */
final class FailureLog
{
    private static final Set<Class<?>> LOGGED = ConcurrentHashMap.newKeySet();

    private FailureLog()
    {
    }

    /**
     * @param source the class that failed, not {@code null}
     * @param failure the failure, not {@code null}
     */
    static void log(Class<?> source, Throwable failure)
    {
        if (LOGGED.add(source))
        {
            Platform.getLog(FailureLog.class).error(source.getSimpleName() + ": " + failure, failure); //$NON-NLS-1$
        }
    }
}
