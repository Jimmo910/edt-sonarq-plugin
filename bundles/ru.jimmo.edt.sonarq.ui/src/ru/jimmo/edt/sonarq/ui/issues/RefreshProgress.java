/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import ru.jimmo.edt.sonarq.core.localanalysis.CheckStage;

/**
 * The progress of loading issues from the server or of checking the whole project.
 *
 * @param loaded the number of issues read or of modules checked so far
 * @param total the number of issues to read or of modules to check, {@code 0} when it is not known yet
 * @param stopping whether it was cancelled and only its end is awaited
 * @param note what happens before the work itself, for example the download of the engine, or {@code null}
 * @param scope the branch or the merge request being loaded, or {@code null} when it is the shown one
 * @param stage what the check of the whole project does, or {@code null} for a load and as long as it is not known
 */
public record RefreshProgress(int loaded, int total, boolean stopping, String note, ScopeOption scope,
    CheckStage stage)
{
    /** The check was cancelled, but still runs. */
    public static final RefreshProgress STOPPING = new RefreshProgress(0, 0, true, null, null, null);

    /**
     * @param loaded the number of issues read so far
     * @param total the number of issues to read, {@code 0} when it is not known yet
     */
    public RefreshProgress(int loaded, int total)
    {
        this(loaded, total, false, null, null, null);
    }

    /**
     * @param note what is being prepared for the check, not {@code null}
     * @return the progress of a check that has not begun, never {@code null}
     */
    public static RefreshProgress preparing(String note)
    {
        return new RefreshProgress(0, 0, false, note, null, null);
    }
}
