/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.Set;

/**
 * Everything the merge of one file depends on.
 *
 * @param path the project-relative path of the current file, not {@code null}
 * @param text the current text, or {@code null} when the file was not read; the server's lines are then kept as
 *     reported
 * @param deleted whether the file was deleted locally
 * @param liveState the state of the live analysis of {@code text}, not {@code null}
 * @param live the last complete live result, possibly of an older text, or {@code null}
 * @param changedLines the 1-based lines of the text of {@code live} known to be changed, or {@code null} when
 *     unknown; used only when the analysed text is not available
 * @param baseline the issues of the analysed branch, or {@code null} when they are not loaded
 * @param mergeRequest the issues of the merge request, or {@code null} when there is none
 */
public record FileMergeInput(String path, SourceText text, boolean deleted, LiveState liveState,
    LiveAnalysis live, Set<Integer> changedLines, ServerLayer baseline, ServerLayer mergeRequest)
{
}
