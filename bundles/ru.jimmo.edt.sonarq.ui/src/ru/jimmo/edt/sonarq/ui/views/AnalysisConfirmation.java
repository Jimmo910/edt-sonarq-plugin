/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.function.BooleanSupplier;

import ru.jimmo.edt.sonarq.core.provider.AnalysisTarget;

/** Asks the user whether an analysis may overwrite what the server already has. */
@FunctionalInterface
public interface AnalysisConfirmation
{
    /**
     * Asks and waits for the answer. Called in the analysis job's thread.
     *
     * @param target the established target, not {@code null}
     * @param cancelled tells whether the job was cancelled while waiting, not {@code null}
     * @return {@code true} only when the user agreed
     */
    boolean confirm(AnalysisTarget target, BooleanSupplier cancelled);
}
