/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

/**
 * The identity of a merged issue, stable while the text around the issue changes.
 *
 * @param origin who reported the issue, not {@code null}
 * @param value the server's issue key, or a fingerprint of the rule, the message and the line for a live
 *     issue, not {@code null}
 */
public record IssueId(IssueOrigin origin, String value)
{
}
