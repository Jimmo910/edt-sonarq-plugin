/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;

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
            .allMatch(issue -> text.has(issue.line()) && issue.lineHash().equals(hash(text.line(issue.line()))));
    }

    /**
     * @param line the line, not {@code null}
     * @return the MD5 of the line without spaces and tabs, never {@code null}
     */
    static String hash(String line)
    {
        String compact = line.replace(" ", "") //$NON-NLS-1$ //$NON-NLS-2$
            .replace("\t", ""); //$NON-NLS-1$ //$NON-NLS-2$
        try
        {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("MD5").digest(compact.getBytes(StandardCharsets.UTF_8))); //$NON-NLS-1$
        }
        catch (NoSuchAlgorithmException e)
        {
            // MD5 is required of every Java platform.
            throw new IllegalStateException(e);
        }
    }
}
