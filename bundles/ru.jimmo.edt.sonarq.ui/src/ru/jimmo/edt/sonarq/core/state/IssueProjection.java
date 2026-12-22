/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.state;

import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.SeverityCounts;

/**
 * A part of a snapshot, as one scope of the view shows it.
 *
 * @param known {@code false} when the scope itself could not be determined; the projection is then empty, but
 *     this does not mean that there are no issues
 * @param files the files with their issues, ordered by path, not {@code null}
 * @param withoutFile the issues of the project itself and of files outside the workspace project, not
 *     {@code null}
 * @param counts the counts of all these issues, not {@code null}
 * @param fixedLocally the number of server issues the user fixed in these files, empty when it is not known which
 *     files he changed. Issues hidden in other files are not counted: the local copy may be older than the analysed one
 */
public record IssueProjection(boolean known, List<FileIssues> files, List<MergedIssue> withoutFile,
    SeverityCounts counts, OptionalInt fixedLocally)
{
    /**
     * Builds a projection of a known scope.
     *
     * @param files the files, ordered by path, not {@code null}
     * @param withoutFile the issues without a file, not {@code null}
     * @param changes the files the user changed, not {@code null}
     * @return the projection, never {@code null}
     */
    static IssueProjection of(Collection<FileIssues> files, List<MergedIssue> withoutFile, ChangeScope changes)
    {
        SeverityCounts counts = SeverityCounts.of(withoutFile);
        int fixed = 0;
        for (FileIssues file : files)
        {
            counts = counts.plus(file.counts());
            fixed += changes.paths().contains(file.path()) ? file.hidden().size() : 0;
        }
        return new IssueProjection(true, List.copyOf(files), withoutFile, counts,
            changes.known() ? OptionalInt.of(fixed) : OptionalInt.empty());
    }

    /**
     * @return the projection of a scope that could not be determined, never {@code null}
     */
    static IssueProjection unknown()
    {
        return new IssueProjection(false, List.of(), List.of(), SeverityCounts.ZERO, OptionalInt.empty());
    }
}
