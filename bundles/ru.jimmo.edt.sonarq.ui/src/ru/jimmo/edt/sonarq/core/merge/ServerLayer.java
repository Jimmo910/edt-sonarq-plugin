/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.List;
import java.util.Objects;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * What one server analysis says about one file.
 *
 * @param listed the unresolved server issues of the file, with the lines of the text they were reported on, not
 *     {@code null}
 * @param complete whether the list has every issue of the analysis, or whatever it lacks was left out knowingly; the
 *     silence of any other list proves nothing
 * @param analysed the file at the analysed revision, not {@code null}
 */
public record ServerLayer(ListedIssues listed, boolean complete, AnalysedFile analysed)
{
    /** Rejects {@code null}. */
    public ServerLayer
    {
        Objects.requireNonNull(listed);
        Objects.requireNonNull(analysed);
    }

    /**
     * @return the issues, never {@code null}
     */
    public List<SonarIssue> issues()
    {
        return listed.all();
    }

    /**
     * Tells whether an issue was reported on the analysed text.
     *
     * @param issue an issue of this layer, not {@code null}
     * @return {@code false} when the text is not known, or the issue is of another analysis, or its line does not
     *     exist or has another hash
     */
    boolean isOnAnalysedText(SonarIssue issue)
    {
        SourceText text = analysed.text();
        if (text == null || !listed.isReportedAt(issue, analysed.analysisId()))
        {
            return false;
        }
        return issue.line() <= 0 || text.has(issue.line())
            && (issue.lineHash().isEmpty() || issue.lineHash().equals(text.hash(issue.line())));
    }
}
