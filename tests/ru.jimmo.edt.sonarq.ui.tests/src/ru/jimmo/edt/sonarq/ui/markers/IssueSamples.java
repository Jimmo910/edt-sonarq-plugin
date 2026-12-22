/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.util.List;
import java.util.TreeMap;

import org.eclipse.jface.text.Document;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssueId;
import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.LiveMode;
import ru.jimmo.edt.sonarq.core.merge.LiveState;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.Novelty;
import ru.jimmo.edt.sonarq.core.merge.SeverityCounts;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;
import ru.jimmo.edt.sonarq.core.state.LayerStatus;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.core.suppress.LineAnchor;

/** Builds merged issues and snapshots for tests. */
public final class IssueSamples
{
    private IssueSamples()
    {
    }

    /** An issue of the live analysis at a verified line of the text. */
    public static MergedIssue live(String key, int line, String text)
    {
        return issue(key, SonarSeverity.MAJOR, IssuePlace.LINE, line, null,
            LineAnchor.of(new Document(text), line));
    }

    public static MergedIssue issue(String key, SonarSeverity severity, IssuePlace place, int line,
        TextRange range, String anchor)
    {
        SonarIssue issue = new SonarIssue(key, "bsl:Rule", severity, SonarIssueType.CODE_SMELL, "p:a.bsl",
            "message of " + key, line, anchor, range, null);
        IssueOrigin origin = place == IssuePlace.LINE ? IssueOrigin.LIVE : IssueOrigin.SERVER;
        return new MergedIssue(new IssueId(origin, key), "a.bsl", issue, origin, place, line, null, Novelty.KNOWN,
            false);
    }

    /** The issues of one file; the text may be {@code null}. */
    public static FileIssues file(String path, String text, MergedIssue... issues)
    {
        return new FileIssues(path, text != null ? SourceText.of(text) : null, List.of(issues), List.of(),
            LiveState.COMPLETE, LiveMode.STANDALONE, false, SeverityCounts.of(List.of(issues)));
    }

    public static ProjectIssuesSnapshot snapshot(FileIssues... files)
    {
        TreeMap<String, FileIssues> byPath = new TreeMap<>();
        for (FileIssues file : files)
        {
            byPath.put(file.path(), file);
        }
        return new ProjectIssuesSnapshot(1, byPath, List.of(), LayerStatus.NOT_LOADED, LayerStatus.NOT_LOADED);
    }
}
