/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.util.Objects;

/**
 * What is known about a failure besides its kind. It stays with the result of the load that failed, because another
 * load may fail in the same way at another address.
 *
 * @param subject what the text for the user names, see {@link SonarServerException#getSubject()}, not {@code null}
 * @param message the technical description, not {@code null}
 */
public record FailureNote(String subject, String message)
{
    /** Nothing is known, or nothing has failed. */
    public static final FailureNote NONE = new FailureNote("", ""); //$NON-NLS-1$ //$NON-NLS-2$

    /** Rejects {@code null}. */
    public FailureNote
    {
        Objects.requireNonNull(subject);
        Objects.requireNonNull(message);
    }

    /**
     * @param failure the failure, or {@code null}
     * @return what is known about it, never {@code null}
     */
    public static FailureNote of(SonarServerException failure)
    {
        return failure == null ? NONE : new FailureNote(failure.getSubject(), failure.getMessage());
    }
}
