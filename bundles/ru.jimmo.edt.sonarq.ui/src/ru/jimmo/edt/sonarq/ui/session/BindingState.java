/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.binding.BindingProposal;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;

/**
 * How the workspace project is connected with a SonarQube project.
 *
 * @param kind the state, not {@code null}
 * @param binding the binding, not {@code null} only for {@link Kind#BOUND}
 * @param proposal what the search found; not {@code null} for {@link Kind#PROPOSED}, for {@link Kind#NONE} only after
 *     a search
 * @param failure why the last search or choice failed, or {@code null} when it did not
 * @param subject what the text about the failure names, for example the proxy, may be empty, not {@code null}
 */
public record BindingState(Kind kind, ProjectBinding binding, BindingProposal proposal, FailureKind failure,
    String subject)
{
    /** The states of the connection. */
    public enum Kind
    {
        /** The session has not looked yet. */
        UNKNOWN,

        /** The address of the server is not set. */
        NOT_CONFIGURED,

        /** The server is being searched. */
        SEARCHING,

        /** No project was found, or the search failed. */
        NONE,

        /** One or several similar projects were found, and the user has to confirm or choose. */
        PROPOSED,

        /** The project is known. */
        BOUND,

        /** The user works without a server on purpose. */
        WITHOUT_SERVER
    }

    static final BindingState UNKNOWN = new BindingState(Kind.UNKNOWN, null, null, null);

    static final BindingState NOT_CONFIGURED = new BindingState(Kind.NOT_CONFIGURED, null, null, null);

    static final BindingState SEARCHING = new BindingState(Kind.SEARCHING, null, null, null);

    static final BindingState NONE = new BindingState(Kind.NONE, null, null, null);

    static final BindingState WITHOUT_SERVER = new BindingState(Kind.WITHOUT_SERVER, null, null, null);

    /** Requires the binding of a bound project. */
    public BindingState
    {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(subject);
        if (kind == Kind.BOUND)
        {
            Objects.requireNonNull(binding);
        }
    }

    /**
     * A state with a failure that names nothing, or without one.
     *
     * @param kind the state, not {@code null}
     * @param binding the binding, not {@code null} only for {@link Kind#BOUND}
     * @param proposal what the search found, or {@code null}
     * @param failure why the last search or choice failed, or {@code null}
     */
    public BindingState(Kind kind, ProjectBinding binding, BindingProposal proposal, FailureKind failure)
    {
        this(kind, binding, proposal, failure, ""); //$NON-NLS-1$
    }

    static BindingState bound(ProjectBinding binding)
    {
        return new BindingState(Kind.BOUND, binding, null, null);
    }

    /**
     * @param proposal the result of a search that did not find a sure project, not {@code null}
     * @return {@link Kind#PROPOSED} when there is something to choose from, else {@link Kind#NONE}
     */
    static BindingState proposed(BindingProposal proposal)
    {
        boolean empty = proposal.projectKey().isEmpty() && proposal.candidates().isEmpty();
        return new BindingState(empty ? Kind.NONE : Kind.PROPOSED, null, proposal, null);
    }

    BindingState failed(FailureKind newFailure, String newSubject)
    {
        return new BindingState(kind == Kind.SEARCHING ? Kind.NONE : kind, binding, proposal, newFailure,
            newSubject);
    }

    /**
     * @return whether the user or the server decided where the issues come from, so that work for the project may start
     */
    public boolean isDecided()
    {
        return kind == Kind.BOUND || kind == Kind.WITHOUT_SERVER;
    }
}
