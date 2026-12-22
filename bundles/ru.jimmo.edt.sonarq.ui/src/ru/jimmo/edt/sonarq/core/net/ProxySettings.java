/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.net.URI;

/** The proxy settings of the development environment. */
@FunctionalInterface
public interface ProxySettings
{
    /**
     * Tells how to reach an address. Asked for every request, so a change of the settings has an effect at once. May
     * read files or ask the operating system: never to be called in the UI thread.
     *
     * @param uri the address, not {@code null}
     * @return the way, never {@code null}
     * @throws RuntimeException if the settings cannot be read; nothing is sent then
     */
    ProxyRoute routeFor(URI uri);
}
