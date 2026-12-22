/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.List;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/**
 * What one server analysis says about one file.
 *
 * @param issues the unresolved server issues of the file, with the lines of the analysed text, not {@code null}
 * @param complete whether the server list is known to be complete; the silence of an incomplete list proves
 *     nothing
 * @param analysed the file at the analysed revision, not {@code null}
 */
public record ServerLayer(List<SonarIssue> issues, boolean complete, AnalysedFile analysed)
{
    /** Copies the list. */
    public ServerLayer
    {
        issues = List.copyOf(issues);
    }
}
