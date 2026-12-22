/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import com.google.gson.JsonObject;

/**
 * Receives what the language server sends on its own. Methods are called on the connection's reader thread and
 * must return quickly.
 */
interface LspListener
{
    /**
     * Called for every notification of the server.
     *
     * @param method the method name, not {@code null}
     * @param params the parameters, never {@code null}; empty when the message has none
     */
    void notificationReceived(String method, JsonObject params);

    /** Called once, after the connection has ended for any reason. */
    void connectionClosed();
}
