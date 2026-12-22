/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.util.Set;

import ru.jimmo.edt.sonarq.core.merge.AnalysedFile;
import ru.jimmo.edt.sonarq.core.merge.LiveAnalysis;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.SourceText;

/**
 * The local state of one file the store works on.
 *
 * @param path the project-relative path, not {@code null}
 * @param lifetime identifies the period between adding and closing the file
 * @param stamp the version of the text
 * @param text the current text, {@code null} for a deleted file
 * @param changedLines the changed lines of the text, {@code null} when unknown
 * @param liveState the state of the live analysis of the text, not {@code null}
 * @param live the last complete live result, {@code null} when there is none
 * @param liveChangedLines the changed lines of the text of {@code live}, {@code null} when unknown
 * @param baseline the file at the revision of the branch analysis, not {@code null}
 * @param mergeRequest the file at the revision of the merge request analysis, not {@code null}
 */
record WorkingFile(String path, long lifetime, long stamp, SourceText text, Set<Integer> changedLines,
    LiveState liveState, LiveAnalysis live, Set<Integer> liveChangedLines, AnalysedFile baseline,
    AnalysedFile mergeRequest)
{
    static WorkingFile added(String path, long lifetime)
    {
        AnalysedFile pending = AnalysedFile.pending(path, null);
        return new WorkingFile(path, lifetime, 0, null, null, LiveState.PENDING, null, null, pending, pending);
    }

    boolean deleted()
    {
        return text == null;
    }

    AnalysedFile analysed(Layer layer)
    {
        return layer == Layer.BASELINE ? baseline : mergeRequest;
    }

    WorkingFile withText(SourceText newText, Set<Integer> newChangedLines)
    {
        return new WorkingFile(path, lifetime, stamp + 1, newText, newChangedLines, LiveState.PENDING, live,
            liveChangedLines, baseline, mergeRequest);
    }

    /**
     * @return this file as a deleted one, without the live result of its text, never {@code null}
     */
    WorkingFile withoutText()
    {
        return new WorkingFile(path, lifetime, stamp + 1, null, null, LiveState.NOT_ANALYSED, null, null, baseline,
            mergeRequest);
    }

    WorkingFile withLive(LiveState newState, LiveAnalysis newLive)
    {
        return new WorkingFile(path, lifetime, stamp, text, changedLines, newState, newLive, changedLines, baseline,
            mergeRequest);
    }

    /**
     * @return this file with the last complete result kept, never {@code null}
     */
    WorkingFile withFailedLive()
    {
        return new WorkingFile(path, lifetime, stamp, text, changedLines, LiveState.FAILED, live, liveChangedLines,
            baseline, mergeRequest);
    }

    WorkingFile withAnalysed(Layer layer, AnalysedFile file)
    {
        return new WorkingFile(path, lifetime, stamp, text, changedLines, liveState, live, liveChangedLines,
            layer == Layer.BASELINE ? file : baseline, layer == Layer.BASELINE ? mergeRequest : file);
    }

    /**
     * @return this file with its results marked as those of an older engine, never {@code null}
     */
    WorkingFile withOldEngine()
    {
        return new WorkingFile(path, lifetime, stamp, text, changedLines,
            liveState == LiveState.COMPLETE ? LiveState.STALE : liveState, live, liveChangedLines,
            baseline.outdated(), mergeRequest.outdated());
    }
}
