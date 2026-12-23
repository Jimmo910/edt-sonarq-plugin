/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

/**
 * Follows the analysis of the files. A progress monitor given to {@link AnalyzeRunner#analyze} that also implements
 * this interface is told how far the engine is, if the engine tells it.
 */
public interface AnalysisProgress
{
    /**
     * Called in the thread that reads the output of the engine, for every update.
     *
     * @param progress how far the engine is, not {@code null}
     */
    void analyzed(EngineProgress progress);
}
