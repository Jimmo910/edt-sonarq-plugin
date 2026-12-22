/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * The progress of loading issues from the server or of checking the whole project.
 *
 * @param loaded the number of issues read so far
 * @param total the number of issues to read, {@code 0} when it is not known yet
 * @param stopping whether it was cancelled and only its end is awaited
 */
public record RefreshProgress(int loaded, int total, boolean stopping)
{
    /** The check was cancelled, but still runs. */
    public static final RefreshProgress STOPPING = new RefreshProgress(0, 0, true);

    /**
     * @param loaded the number of issues read so far
     * @param total the number of issues to read, {@code 0} when it is not known yet
     */
    public RefreshProgress(int loaded, int total)
    {
        this(loaded, total, false);
    }
}
