/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

/**
 * What a live result of one file depends on.
 *
 * @param path the project-relative path, not {@code null}
 * @param binding the generation of the binding
 * @param checkout the generation of the checkout
 * @param engine the generation of the engine and its profile
 * @param lifetime identifies the period between adding and closing the file
 * @param stamp the version of the text
 */
public record FileTicket(String path, long binding, long checkout, long engine, long lifetime, long stamp)
{
}
