/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.live.LiveFailure;

/**
 * The state of the live analysis.
 *
 * @param kind the state, not {@code null}
 * @param offReason why it does not run, not {@code null} only for {@link Kind#OFF}
 * @param problem what failed, not {@code null} only for {@link Kind#FAILED}
 * @param failure the details of {@link Problem#ENGINE}, for a crash also while the engine is started again
 *     ({@link Kind#PREPARING}); otherwise {@code null}
 * @param detail technical text for a log, may be empty, not {@code null}
 * @param downloaded the number of bytes downloaded so far, only for {@link Kind#INSTALLING}
 * @param downloadSize the size of the download, {@code 0} when it is not known
 * @param localRules whether the project has a server, but its rules could not be loaded, so that the local settings are
 *     used until they are
 */
public record EngineStatus(Kind kind, OffReason offReason, Problem problem, LiveFailure failure, String detail,
    long downloaded, long downloadSize, boolean localRules)
{
    /** The states of the live analysis. */
    public enum Kind
    {
        /** Not running, see the reason. */
        OFF,

        /** The engine is being downloaded. */
        INSTALLING,

        /** The engine reads the configuration, or waits for the rules of the server. */
        PREPARING,

        /** Changed modules are analysed. An idle engine is ended and started again on its own. */
        READY,

        /** Something failed; {@link ProjectSession#retryLive()} tries again. */
        FAILED
    }

    /** Why the live analysis does not run. */
    public enum OffReason
    {
        /** It is switched off in the settings. */
        DISABLED,

        /** The project is not bound, and the user has not decided to work without a server. */
        NOT_BOUND,

        /** There is nothing to analyse. */
        NO_CHANGES,

        /** The engine works for the project of the active editor. Results that are there stay. */
        OTHER_PROJECT
    }

    /** What failed. */
    public enum Problem
    {
        /** The engine could not be downloaded or unpacked. It is tried again after a while. */
        INSTALLATION,

        /** The engine file of the settings does not exist. */
        ENGINE_FILE,

        /** The copy of the metadata could not be written. */
        MIRROR,

        /** The rules of the server or the configuration file of the project cannot be used. */
        CONFIGURATION,

        /** The engine did not start or stopped working for good. */
        ENGINE
    }

    static final EngineStatus PREPARING =
        new EngineStatus(Kind.PREPARING, null, null, null, "", 0, 0); //$NON-NLS-1$

    static final EngineStatus READY = new EngineStatus(Kind.READY, null, null, null, "", 0, 0); //$NON-NLS-1$

    /** Requires the details that belong to the kind. */
    public EngineStatus
    {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(detail);
        if ((kind == Kind.OFF) != (offReason != null) || (kind == Kind.FAILED) != (problem != null))
        {
            throw new IllegalArgumentException("details of another state"); //$NON-NLS-1$
        }
    }

    /**
     * A state with the rules the user expects.
     *
     * @param kind the state, not {@code null}
     * @param offReason why it does not run, or {@code null}
     * @param problem what failed, or {@code null}
     * @param failure the details, or {@code null}
     * @param detail technical text, not {@code null}
     * @param downloaded the number of bytes downloaded so far
     * @param downloadSize the size of the download
     */
    public EngineStatus(Kind kind, OffReason offReason, Problem problem, LiveFailure failure, String detail,
        long downloaded, long downloadSize)
    {
        this(kind, offReason, problem, failure, detail, downloaded, downloadSize, false);
    }

    EngineStatus withLocalRules()
    {
        return new EngineStatus(kind, offReason, problem, failure, detail, downloaded, downloadSize, true);
    }

    static EngineStatus off(OffReason reason)
    {
        return new EngineStatus(Kind.OFF, reason, null, null, "", 0, 0); //$NON-NLS-1$
    }

    static EngineStatus installing(long downloaded, long size)
    {
        return new EngineStatus(Kind.INSTALLING, null, null, null, "", downloaded, Math.max(0, size)); //$NON-NLS-1$
    }

    static EngineStatus restarting(LiveFailure failure)
    {
        return new EngineStatus(Kind.PREPARING, null, null, failure, failure.detail(), 0, 0);
    }

    static EngineStatus failed(Problem problem, LiveFailure failure, String detail)
    {
        return new EngineStatus(Kind.FAILED, null, problem, failure, detail, 0, 0);
    }
}
