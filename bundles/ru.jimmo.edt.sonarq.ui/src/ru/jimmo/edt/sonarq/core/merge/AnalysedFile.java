/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.Objects;

/**
 * A file as one server analysis saw it.
 *
 * @param path the project-relative path in that analysis; differs from the current one for a renamed file. Not
 *     {@code null}
 * @param analysisId identifies the analysis, the same as in the issues of the layer, or {@code null} when it is not
 *     known
 * @param presence whether the text is there, not {@code null}
 * @param text the text, not {@code null} only for {@link Presence#PRESENT}
 * @param liveState the state of the live analysis of this text, not {@code null}
 * @param analysis the live result of this text, or {@code null} when there is none
 */
public record AnalysedFile(String path, String analysisId, Presence presence, SourceText text, LiveState liveState,
    LiveAnalysis analysis)
{
    /** Whether the analysed text is there. */
    public enum Presence
    {
        /** The text is known. */
        PRESENT,
        /** The file did not exist at the analysed revision. */
        ABSENT,
        /** The text is being read. */
        PENDING,
        /** The text cannot be read: no git, a shallow clone, an unknown analysis. */
        UNAVAILABLE
    }

    /** Checks that a known text belongs to a known analysis. */
    public AnalysedFile
    {
        Objects.requireNonNull(path);
        if (presence == Presence.PRESENT && (text == null || analysisId == null))
        {
            throw new IllegalArgumentException("a present file needs a text and an analysis"); //$NON-NLS-1$
        }
    }

    /**
     * @param path the path at the analysed revision, not {@code null}
     * @param analysisId identifies the analysis, may be {@code null}
     * @return a file whose text is being read, never {@code null}
     */
    public static AnalysedFile pending(String path, String analysisId)
    {
        return new AnalysedFile(path, analysisId, Presence.PENDING, null, LiveState.PENDING, null);
    }

    /**
     * @param path the current path, not {@code null}
     * @param analysisId identifies the analysis, may be {@code null}
     * @return a file that was added after the analysed revision, never {@code null}
     */
    public static AnalysedFile absent(String path, String analysisId)
    {
        return new AnalysedFile(path, analysisId, Presence.ABSENT, null, LiveState.COMPLETE, null);
    }

    /**
     * @param path the path at the analysed revision, not {@code null}
     * @param analysisId identifies the analysis, may be {@code null}
     * @return a file whose text cannot be read, never {@code null}
     */
    public static AnalysedFile unavailable(String path, String analysisId)
    {
        return new AnalysedFile(path, analysisId, Presence.UNAVAILABLE, null, LiveState.FAILED, null);
    }

    /**
     * @param path the path at the analysed revision, not {@code null}
     * @param analysisId identifies the analysis, not {@code null}
     * @param text the text, not {@code null}
     * @param liveState why there is no live result: {@link LiveState#PENDING}, {@link LiveState#FAILED} or
     *     {@link LiveState#NOT_ANALYSED}
     * @return a file with a text but without a live result, never {@code null}
     */
    public static AnalysedFile withText(String path, String analysisId, SourceText text, LiveState liveState)
    {
        return new AnalysedFile(path, analysisId, Presence.PRESENT, text, liveState, null);
    }

    /**
     * @param path the path at the analysed revision, not {@code null}
     * @param analysisId identifies the analysis, not {@code null}
     * @param analysis the live result of the text, not {@code null}
     * @return a file with a text and its live result, never {@code null}
     */
    public static AnalysedFile analysed(String path, String analysisId, LiveAnalysis analysis)
    {
        return new AnalysedFile(path, analysisId, Presence.PRESENT, analysis.text(), LiveState.COMPLETE, analysis);
    }

    /**
     * @return this file with its live result marked as one of an older engine or profile, never {@code null}
     */
    public AnalysedFile outdated()
    {
        return analysis == null ? this
            : new AnalysedFile(path, analysisId, presence, text, LiveState.STALE, analysis);
    }
}
