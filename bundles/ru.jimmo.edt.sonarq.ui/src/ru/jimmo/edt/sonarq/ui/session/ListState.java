/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.FailureNote;
import ru.jimmo.edt.sonarq.core.localanalysis.CheckStage;
import ru.jimmo.edt.sonarq.core.serverdata.ScopeChoice;

/**
 * The state of the list of issues of the server. How complete it is and when it was loaded tells
 * {@link ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot#baseline()}.
 *
 * @param kind what is shown, not {@code null}
 * @param progress the progress of the running refresh, or {@code null} when none is running
 * @param failure why the last refresh failed, or {@code null} when it did not or the reason is in the scope
 * @param subject what the text about the failure names, for example the proxy, may be empty, not {@code null}
 * @param detail technical text about the failure, may be empty, not {@code null}
 * @param stopping whether the running check of the whole project was cancelled, but has not ended yet
 * @param uncovered the project-relative paths of the modules that were changed since the check began, so that the list
 *     says nothing about their present texts, not {@code null}
 */
public record ListState(Kind kind, Progress progress, FailureKind failure, String subject, String detail,
    boolean stopping, Set<String> uncovered)
{
    /** What is shown. */
    public enum Kind
    {
        /** Nothing was loaded. */
        EMPTY,

        /** The list of an earlier session: the server has not been asked yet, or there is none. */
        CACHED,

        /** The last refresh succeeded. */
        LOADED,

        /** The last refresh failed or another branch was checked out since; an earlier list, if any, is shown. */
        STALE
    }

    /**
     * How far a refresh is.
     *
     * @param loaded the number of issues loaded so far
     * @param total the number of issues the server has, {@code 0} as long as it is not known
     * @param installing whether the check of the whole project still waits for the download of the engine
     * @param scope the branch or the merge request being loaded when the shown list is that of another one, or
     *     {@code null}
     * @param stage what the check of the whole project does, or {@code null} for a load and as long as the engine has
     *     told nothing. The numbers are those of the modules then
     */
    public record Progress(int loaded, int total, boolean installing, ScopeChoice scope, CheckStage stage)
    {
        /**
         * The progress of a load, or of a check whose engine has told nothing.
         *
         * @param loaded the number of issues loaded so far
         * @param total the number of issues the server has, {@code 0} as long as it is not known
         * @param installing whether the check still waits for the download of the engine
         * @param scope the branch or the merge request being loaded, or {@code null}
         */
        public Progress(int loaded, int total, boolean installing, ScopeChoice scope)
        {
            this(loaded, total, installing, scope, null);
        }

        /**
         * The progress of a load, or of a check that has its engine.
         *
         * @param loaded the number of issues loaded so far
         * @param total the number of issues the server has, {@code 0} as long as it is not known
         */
        public Progress(int loaded, int total)
        {
            this(loaded, total, false, null);
        }
    }

    static final ListState EMPTY = new ListState(Kind.EMPTY, null, null, ""); //$NON-NLS-1$

    /** Requires the kind and the texts. */
    public ListState
    {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(subject);
        Objects.requireNonNull(detail);
        uncovered = Set.copyOf(uncovered);
    }

    /**
     * A list that covers every module, with a failure that names nothing.
     *
     * @param kind what is shown, not {@code null}
     * @param progress the progress of the running refresh, or {@code null}
     * @param failure why the last refresh failed, or {@code null}
     * @param detail technical text about the failure, not {@code null}
     */
    public ListState(Kind kind, Progress progress, FailureKind failure, String detail)
    {
        this(kind, progress, failure, "", detail, false, Set.of()); //$NON-NLS-1$
    }

    /**
     * @return whether a refresh is running
     */
    public boolean isLoading()
    {
        return progress != null;
    }

    ListState loading(int loaded, int total)
    {
        return loading(loaded, total, null);
    }

    ListState loading(int loaded, int total, ScopeChoice scope)
    {
        return new ListState(kind, new Progress(loaded, total, false, scope), failure, subject, detail, false,
            uncovered);
    }

    ListState checking(int checked, int total, CheckStage stage)
    {
        return new ListState(kind, new Progress(checked, total, false, null, stage), failure, subject, detail, false,
            uncovered);
    }

    ListState installing()
    {
        return new ListState(kind, new Progress(0, 0, true, null), failure, subject, detail, false, uncovered);
    }

    ListState idle()
    {
        return new ListState(kind, null, failure, subject, detail, false, uncovered);
    }

    ListState stopped()
    {
        return new ListState(kind, new Progress(0, 0), failure, subject, detail, true, uncovered);
    }

    ListState withUncovered(Set<String> paths)
    {
        return new ListState(kind, progress, failure, subject, detail, stopping, paths);
    }

    ListState withKind(Kind newKind)
    {
        return new ListState(newKind, progress, failure, subject, detail, stopping, uncovered);
    }

    static ListState finished(FailureKind failure, boolean failed, FailureNote note)
    {
        return new ListState(failed ? Kind.STALE : Kind.LOADED, null, failure, note.subject(), note.message(), false,
            Set.of());
    }
}
