/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.localanalysis.BslUpdateChannel;

/**
 * The settings a session depends on. The token is not among them: reading it may ask the user for a password, so it is
 * read only when the server is really called.
 *
 * @param serverUrl the address of the server, or {@code null} when it is not set
 * @param withoutServer whether the user works without a server on purpose
 * @param liveAnalysis whether changed modules are analysed live
 * @param refreshMillis the period of the automatic refresh in milliseconds, {@code 0} when it is off
 * @param channel which version of the engine to install, not {@code null}
 * @param executable the engine to use instead of an installed one, or {@code null}
 * @param disabledRules the names of the diagnostics switched off for the work without a server, not {@code null}
 */
public record SessionSettings(String serverUrl, boolean withoutServer, boolean liveAnalysis, long refreshMillis,
    BslUpdateChannel channel, Path executable, Set<String> disabledRules)
{
    /** Copies the set. */
    public SessionSettings
    {
        Objects.requireNonNull(channel);
        disabledRules = Set.copyOf(disabledRules);
    }

    /**
     * @param other other settings, not {@code null}
     * @return whether both lead to the same engine and the same local rules
     */
    boolean hasSameEngine(SessionSettings other)
    {
        return channel == other.channel && Objects.equals(executable, other.executable)
            && disabledRules.equals(other.disabledRules);
    }
}
