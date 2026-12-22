/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Collection;

import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;

/** Checks a text against the hashes the server keeps for the lines with issues. */
final class LineHashes
{
    private LineHashes()
    {
    }

    /**
     * @param text the text, not {@code null}
     * @param issues the issues of the file, not {@code null}
     * @return whether every line with a known hash is as the server analysed it; {@code true} when no hash is known
     */
    static boolean match(SourceText text, Collection<SonarIssue> issues)
    {
        return issues.stream().filter(issue -> issue.line() > 0 && !issue.lineHash().isEmpty())
            .allMatch(issue -> text.has(issue.line()) && issue.lineHash().equals(text.hash(issue.line())));
    }
}
