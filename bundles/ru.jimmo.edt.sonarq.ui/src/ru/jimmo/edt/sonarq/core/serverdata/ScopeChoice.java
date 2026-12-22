/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Objects;

/**
 * What the user chose to see instead of the automatic scope.
 *
 * @param kind what was chosen, not {@code null}
 * @param value the name of the branch or the key of the merge request, not {@code null}
 */
public record ScopeChoice(Kind kind, String value)
{
    /** The kinds of a choice. */
    public enum Kind
    {
        /** One branch without any merge request. */
        BRANCH,
        /** One merge request. */
        MERGE_REQUEST
    }

    /** Rejects {@code null}. */
    public ScopeChoice
    {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(value);
    }
}
