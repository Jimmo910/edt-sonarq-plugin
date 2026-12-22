/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.time.Duration;
import java.util.List;

/**
 * The time limits of a {@link LiveEngine}.
 *
 * @param start the limit from the creation of the process to readiness
 * @param request the limit of one analysis request; a server that exceeds it is restarted
 * @param settle the pause after the server has reported the end of reading the workspace
 * @param silence the pause that counts as readiness when the server reports no such progress
 * @param idle how long a ready server is kept without requests
 * @param restartPauses the pauses before the first, second and further restarts in a row; when they are used up,
 *     the engine fails
 * @param stable how long a server has to work for its failure to count as the first in a row again
 */
public record LiveTimings(Duration start, Duration request, Duration settle, Duration silence, Duration idle,
    List<Duration> restartPauses, Duration stable)
{
    /** The limits for real projects: the largest measured configuration needs 70 s to start, a module 8 s. */
    public static final LiveTimings DEFAULT = new LiveTimings(Duration.ofMinutes(5), Duration.ofSeconds(60),
        Duration.ofSeconds(1), Duration.ofSeconds(10), Duration.ofMinutes(15),
        List.of(Duration.ofSeconds(2), Duration.ofSeconds(15), Duration.ofSeconds(60)), Duration.ofMinutes(10));

    /** Copies the list. */
    public LiveTimings
    {
        restartPauses = List.copyOf(restartPauses);
    }
}
