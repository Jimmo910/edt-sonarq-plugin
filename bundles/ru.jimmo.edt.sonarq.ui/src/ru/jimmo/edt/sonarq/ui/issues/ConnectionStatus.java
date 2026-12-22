/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * The state of the connection between the workspace project and the server.
 *
 * @param kind the state, not {@code null}
 * @param server the address of the server, or {@code null} when it is not set
 * @param proposedProject the name of the server project the plugin found, only for {@link Kind#PROPOSED}
 * @param problem what the server answered, one sentence for the user, or {@code null}
 */
public record ConnectionStatus(Kind kind, String server, String proposedProject, String problem)
{
    /** The states of the connection. */
    public enum Kind
    {
        /** The address or the token of the server is not set. */
        NOT_CONFIGURED,
        /** The plugin is looking for the project on the server. */
        SEARCHING,
        /** The project was not found on the server, or there are several similar ones. */
        NOT_BOUND,
        /** A project was found, and the user has to confirm it. */
        PROPOSED,
        /** Everything is set up, and the last request succeeded or none was made yet. */
        CONNECTED,
        /** The server does not answer. */
        UNREACHABLE,
        /** The server rejected the token, or the token gives no access to the project. */
        DENIED,
        /** The user works without a server on purpose. */
        WITHOUT_SERVER
    }

    /** The server is not set up. */
    public static final ConnectionStatus NOT_CONFIGURED = of(Kind.NOT_CONFIGURED);

    /** The connection works. */
    public static final ConnectionStatus CONNECTED = of(Kind.CONNECTED);

    /** The user works without a server. */
    public static final ConnectionStatus WITHOUT_SERVER = of(Kind.WITHOUT_SERVER);

    /**
     * @param kind the state, not {@code null}
     * @return the status without details, never {@code null}
     */
    public static ConnectionStatus of(Kind kind)
    {
        return new ConnectionStatus(kind, null, null, null);
    }

    /**
     * @param server the address of the server, or {@code null}
     * @param name the name of the server project, not {@code null}
     * @return the status that asks the user to confirm the project, never {@code null}
     */
    public static ConnectionStatus proposed(String server, String name)
    {
        return new ConnectionStatus(Kind.PROPOSED, server, name, null);
    }

    /**
     * @param kind {@link Kind#UNREACHABLE} or {@link Kind#DENIED}
     * @param problem what happened, one sentence for the user, or {@code null}
     * @return the status, never {@code null}
     */
    public static ConnectionStatus failed(Kind kind, String problem)
    {
        return new ConnectionStatus(kind, null, null, problem);
    }
}
