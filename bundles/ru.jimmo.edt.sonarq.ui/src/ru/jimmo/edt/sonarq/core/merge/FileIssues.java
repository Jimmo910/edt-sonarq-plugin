/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.List;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * The reconciled issues of one file.
 *
 * @param path the project-relative path of the current file, not {@code null}
 * @param text the text the places refer to, or {@code null} when the file was not read
 * @param issues the issues, ordered by line, issues without a known line last, not {@code null}
 * @param fixedLocally the server issues hidden because the local text no longer has them, not {@code null}
 * @param liveState the state of the live analysis, not {@code null}
 * @param liveMode how the live result was used, not {@code null}
 * @param stale whether live additions and removals come from an older text, engine or profile
 * @param counts the counts of {@code issues}, not {@code null}
 */
public record FileIssues(String path, SourceText text, List<MergedIssue> issues, List<SonarIssue> fixedLocally,
    LiveState liveState, LiveMode liveMode, boolean stale, SeverityCounts counts)
{
    /** Copies the lists. */
    public FileIssues
    {
        issues = List.copyOf(issues);
        fixedLocally = List.copyOf(fixedLocally);
    }
}
