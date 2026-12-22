/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import java.util.Objects;

/**
 * A file of the workspace project that differs from the merge base.
 *
 * @param path the project-relative path; the old one for a deleted file, not {@code null}
 * @param kind how it differs, not {@code null}
 * @param oldPath the project-relative path at the merge base; differs from {@code path} only for a renamed file, and
 *     is {@code null} for an added one
 */
public record LocalChange(String path, Kind kind, String oldPath)
{
    /** How a file differs. */
    public enum Kind
    {
        /** It is new, tracked by git or not. */
        ADDED,
        /** Its content differs, or it has unsaved changes. */
        MODIFIED,
        /** It is not there any more. */
        DELETED,
        /** It was moved within the project, possibly with changes. */
        RENAMED
    }

    /** Requires the path and the kind. */
    public LocalChange
    {
        Objects.requireNonNull(path);
        Objects.requireNonNull(kind);
    }
}
