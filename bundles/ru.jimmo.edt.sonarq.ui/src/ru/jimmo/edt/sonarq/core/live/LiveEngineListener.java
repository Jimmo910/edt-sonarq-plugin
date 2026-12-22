/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.util.Optional;

/** Follows the state of a {@link LiveEngine}. */
@FunctionalInterface
public interface LiveEngineListener
{
    /**
     * Called after the state has changed: in order, never on the thread that caused the change, outside the
     * locks of the engine. {@link LiveEngine#state()} may already be ahead of the reported state.
     *
     * @param state the new state, not {@code null}
     * @param failure the last failure; present in {@link LiveEngineState#FAILED} and in
     *     {@link LiveEngineState#STARTING} after a crash
     */
    void stateChanged(LiveEngineState state, Optional<LiveFailure> failure);
}
