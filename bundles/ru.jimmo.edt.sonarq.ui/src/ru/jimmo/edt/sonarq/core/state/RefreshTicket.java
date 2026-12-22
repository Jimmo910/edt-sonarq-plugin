/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

/**
 * What a server refresh depends on.
 *
 * @param layer the refreshed layer, not {@code null}
 * @param binding the generation of the binding
 * @param checkout the generation of the checkout
 * @param refresh the generation of the refresh of this layer
 */
public record RefreshTicket(Layer layer, long binding, long checkout, long refresh)
{
}
