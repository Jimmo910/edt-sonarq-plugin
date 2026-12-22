/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.merge.AnalysedFile;
import ru.jimmo.edt.sonarq.core.merge.LiveAnalysis;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.scope.LocalChange;
import ru.jimmo.edt.sonarq.core.serverdata.AnalysedText;
import ru.jimmo.edt.sonarq.core.state.Layer;
import ru.jimmo.edt.sonarq.ui.session.LayerTexts.OldText;

/** What {@link ChangedModules} knows about one changed or open module. Used on the lane of the session only. */
final class TrackedModule
{
    final String path;

    /** How the file was changed, {@code null} when it was not. */
    LocalChange change;

    boolean deleted;

    /** Whether the module is analysed live. */
    boolean live;

    /** The current text, {@code null} until it is read. */
    SourceText text;

    /** Whether the saved text has to be read. */
    boolean textWanted;

    /** Whether the saved text could not be read, so that nothing is known about the module. */
    boolean unreadable;

    /** Grows whenever the saved text may have changed, so that a text read before that is recognised. */
    int saves;

    /** Whether something is being read for this module. */
    boolean reading;

    /** The changed lines of {@link #text}, {@code null} when they are not known. */
    Set<Integer> lines;

    /** What {@link #lines} were compared with, {@code null} until they were asked for. */
    LinesBase linesBase;

    /** The live result of {@link #text}, or of an older text, {@code null} when there is none. */
    LiveAnalysis result;

    /** Whether the engine could not analyse {@link #text}. */
    boolean failed;

    private final Map<Layer, Old> olds = new EnumMap<>(Layer.class);

    TrackedModule(String path)
    {
        this.path = path;
    }

    Old old(Layer layer)
    {
        return olds.get(layer);
    }

    void put(Layer layer, Old old)
    {
        olds.put(layer, old);
    }

    void forgetOld()
    {
        olds.clear();
    }

    void forgetOld(Layer layer)
    {
        olds.remove(layer);
    }

    Iterable<Old> olds()
    {
        return olds.values();
    }

    void setText(SourceText newText)
    {
        text = newText;
        lines = null;
        linesBase = null;
        failed = false;
        unreadable = false;
    }

    /** Forgets the text, because the saved one is another one now and cannot be read. */
    void loseText()
    {
        setText(null);
        unreadable = true;
    }

    /** Has the saved text read, also when an older one is being read now. */
    void wantText()
    {
        textWanted = true;
        saves++;
    }

    /** Forgets everything an engine said. */
    void forgetResults()
    {
        result = null;
        failed = false;
        olds.values().forEach(old ->
        {
            old.analysis = null;
            old.failed = false;
        });
    }

    void forgetFailures()
    {
        failed = false;
        olds.values().forEach(old -> old.failed = false);
    }

    /**
     * @return whether the current text was analysed completely
     */
    boolean hasResult()
    {
        return text != null && result != null && result.text().sameLines(text);
    }

    /**
     * @return whether the current text is still to be analysed
     */
    boolean needsResult()
    {
        return text != null && !failed && !hasResult();
    }

    /**
     * @return whether an analysed text cannot be read, so that the changed lines are needed
     */
    boolean lacksOldText()
    {
        return olds.values().stream().anyMatch(old -> old.text.state() == AnalysedText.State.UNAVAILABLE);
    }

    /**
     * What the changed lines of a module are compared with.
     *
     * @param mergeBase the hash of the merge base, {@code null} when the changes are not known
     * @param oldPath the path there, {@code null} for an added module
     */
    record LinesBase(String mergeBase, String oldPath)
    {
    }

    /** The module as the analysis of one list saw it. */
    static final class Old
    {
        /** The list it was read for. */
        final OldTexts source;

        final OldText text;

        LiveAnalysis analysis;

        /** Whether the engine could not analyse it. */
        boolean failed;

        Old(OldTexts source, OldText text)
        {
            this.source = Objects.requireNonNull(source);
            this.text = Objects.requireNonNull(text);
        }

        boolean hasText(SourceText other)
        {
            return text.text() != null && text.text().sameLines(other);
        }

        boolean needsAnalysis()
        {
            return text.text() != null && analysis == null && !failed;
        }

        /**
         * @param live whether the module is analysed live
         * @return the file for the store, never {@code null}
         */
        AnalysedFile toAnalysed(boolean live)
        {
            String analysisId = source.analysisId();
            return switch (text.state())
            {
                case ABSENT -> AnalysedFile.absent(text.path(), analysisId);
                case UNAVAILABLE -> AnalysedFile.unavailable(text.path(), analysisId);
                case PRESENT -> live && analysis != null
                    ? AnalysedFile.analysed(text.path(), analysisId, analysis)
                    : AnalysedFile.withText(text.path(), analysisId, text.text(),
                        !live ? LiveState.NOT_ANALYSED : failed ? LiveState.FAILED : LiveState.PENDING);
            };
        }
    }
}
