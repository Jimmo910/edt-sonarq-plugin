/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

/**
 * The outcomes of two texts of one module, analysed by the same engine with the same rules.
 *
 * @param before the result of the old text, not {@code null}
 * @param after the result of the new text, not {@code null}
 */
public record LivePairResult(LiveResult before, LiveResult after)
{
    /**
     * Tells whether the difference of the results may be used to remove issues.
     *
     * @return {@code true} if both analyses are complete
     */
    public boolean complete()
    {
        return before.status() == LiveResult.Status.COMPLETE && after.status() == LiveResult.Status.COMPLETE;
    }
}
