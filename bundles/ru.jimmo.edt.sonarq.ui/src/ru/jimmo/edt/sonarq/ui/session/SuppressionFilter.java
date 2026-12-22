/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.SeverityCounts;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;

/**
 * Hides issues the current text suppresses. The live analysis would find the same out, but later, and there may be
 * none. Depends on nothing but the text, so an undone suppression brings the issue back.
 *
 * <p>Used on the lane that publishes the issues only.
 */
final class SuppressionFilter
{
    /** The files with something hidden, by path. */
    private final Map<String, FileIssues> filtered = new HashMap<>();

    /**
     * @param snapshot the next snapshot of the project, not {@code null}
     * @param changedPaths the files that differ from the one before, not {@code null}
     * @return the snapshot without suppressed issues, never {@code null}
     */
    ProjectIssuesSnapshot apply(ProjectIssuesSnapshot snapshot, Set<String> changedPaths)
    {
        for (String path : changedPaths)
        {
            FileIssues file = snapshot.files().get(path);
            FileIssues result = file != null ? filter(file) : null;
            if (result != file)
            {
                filtered.put(path, result);
            }
            else
            {
                filtered.remove(path);
            }
        }
        if (filtered.isEmpty())
        {
            return snapshot;
        }
        SortedMap<String, FileIssues> files = new TreeMap<>(snapshot.files());
        files.putAll(filtered);
        return new ProjectIssuesSnapshot(snapshot.version(), files, snapshot.withoutFile(), snapshot.baseline(),
            snapshot.mergeRequest());
    }

    /** Returns the same object when nothing is suppressed. */
    private static FileIssues filter(FileIssues file)
    {
        SuppressedLines lines = file.text() != null && !file.issues().isEmpty() ? SuppressedLines.of(file.text())
            : null;
        if (lines == null || lines.isEmpty())
        {
            return file;
        }
        List<MergedIssue> shown = new ArrayList<>();
        List<SonarIssue> hidden = new ArrayList<>(file.hidden());
        for (MergedIssue merged : file.issues())
        {
            if (merged.place() != IssuePlace.LINE || !lines.contains(merged.issue().ruleKey(), merged.issue().line()))
            {
                shown.add(merged);
            }
            else if (merged.origin() == IssueOrigin.SERVER)
            {
                hidden.add(merged.issue());
            }
        }
        return shown.size() == file.issues().size() ? file
            : new FileIssues(file.path(), file.text(), shown, hidden, file.liveState(), file.liveMode(),
                file.stale(), SeverityCounts.of(shown));
    }
}
