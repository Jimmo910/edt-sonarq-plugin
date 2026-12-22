/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

/** Follows the loading of issues. Called in the thread that loads. */
@FunctionalInterface
public interface LoadProgress
{
    /** Ignores the progress. */
    LoadProgress NONE = (loaded, total) ->
    {
    };

    /**
     * @param loaded the number of issues loaded so far
     * @param total the number of issues the server has
     */
    void loaded(int loaded, int total);
}
