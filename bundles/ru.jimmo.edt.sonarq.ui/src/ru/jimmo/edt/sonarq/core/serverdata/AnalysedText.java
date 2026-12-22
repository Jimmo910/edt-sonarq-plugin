/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.merge.SourceText;

/**
 * The text of a file as the server analysed it.
 *
 * @param state whether there is a text, not {@code null}
 * @param text the text, not {@code null} only for {@link State#PRESENT}
 * @param origin where the answer comes from, or {@code null} for {@link State#UNAVAILABLE}
 * @param failure the failed request of an unavailable text, or {@code null} when no request failed: the analysis
 *     is not known, or the project was analysed again since
 */
public record AnalysedText(State state, SourceText text, Origin origin, FailureKind failure)
{
    /** Whether there is a text. */
    public enum State
    {
        /** The text is known. */
        PRESENT,
        /** The analysis had no such file. */
        ABSENT,
        /** The text cannot be read; this says nothing about the file. */
        UNAVAILABLE
    }

    /** Where an answer comes from. */
    public enum Origin
    {
        /** The disk cache. */
        CACHE,
        /** The local git repository. */
        GIT,
        /** The server. */
        SERVER
    }

    static AnalysedText present(String text, Origin origin)
    {
        return new AnalysedText(State.PRESENT, SourceText.of(text), Objects.requireNonNull(origin), null);
    }

    static AnalysedText absent(Origin origin)
    {
        return new AnalysedText(State.ABSENT, null, Objects.requireNonNull(origin), null);
    }

    static AnalysedText unavailable(FailureKind failure)
    {
        return new AnalysedText(State.UNAVAILABLE, null, null, failure);
    }
}
