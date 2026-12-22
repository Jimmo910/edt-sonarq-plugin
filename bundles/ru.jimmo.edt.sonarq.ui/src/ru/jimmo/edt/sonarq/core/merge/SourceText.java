/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.suppress.LineAnchor;

/**
 * An immutable version of a module's text, addressed by 1-based lines.
 *
 * <p>The byte order mark and the kind of line delimiters are not part of the content. Lines are split as the
 * editor splits them.
 */
public final class SourceText
{
    private static final char BYTE_ORDER_MARK = '\uFEFF';

    private final List<String> lines;

    /** Lazy, guarded by {@code this}. */
    private IDocument document;

    /** Lazy, guarded by {@code this}. */
    private Map<String, List<Integer>> linesByHash;

    private SourceText(List<String> lines)
    {
        this.lines = lines;
    }

    /**
     * @param text the text, not {@code null}
     * @return the source text, never {@code null}
     */
    public static SourceText of(String text)
    {
        List<String> lines = new ArrayList<>();
        int length = text.length();
        int start = length > 0 && text.charAt(0) == BYTE_ORDER_MARK ? 1 : 0;
        int position = start;
        while (position < length)
        {
            char character = text.charAt(position);
            if (character != '\n' && character != '\r')
            {
                position++;
                continue;
            }
            lines.add(text.substring(start, position));
            boolean pair = character == '\r' && position + 1 < length && text.charAt(position + 1) == '\n';
            position += pair ? 2 : 1;
            start = position;
        }
        lines.add(text.substring(start));
        return new SourceText(List.copyOf(lines));
    }

    /**
     * @return the number of lines, at least 1
     */
    public int size()
    {
        return lines.size();
    }

    /**
     * @param line the 1-based line number
     * @return whether the text has the line
     */
    public boolean has(int line)
    {
        return line >= 1 && line <= lines.size();
    }

    /**
     * @param line the 1-based line number
     * @return the line without its delimiter, never {@code null}
     */
    public String line(int line)
    {
        return lines.get(line - 1);
    }

    /**
     * Tells whether two texts differ at most in the byte order mark and the line delimiters.
     *
     * @param other the other text, not {@code null}
     * @return {@code true} when all lines are equal
     */
    public boolean sameLines(SourceText other)
    {
        return this == other || lines.equals(other.lines);
    }

    /**
     * @param line the 1-based line number
     * @return the line without spaces and tabs, never {@code null}
     */
    String compact(int line)
    {
        return line(line).replace(" ", "").replace("\t", ""); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
    }

    /**
     * @param line the 1-based line number
     * @return the number of leading whitespace characters
     */
    int indent(int line)
    {
        String text = line(line);
        return text.length() - text.stripLeading().length();
    }

    /**
     * Computes the hash SonarQube keeps for a line.
     *
     * @param line the 1-based line number
     * @return the MD5 of the line without spaces and tabs, {@link SonarIssue#NO_HASH} for a blank line
     */
    public String hash(int line)
    {
        String compact = compact(line);
        if (compact.isEmpty())
        {
            return SonarIssue.NO_HASH;
        }
        try
        {
            byte[] digest = MessageDigest.getInstance("MD5") //$NON-NLS-1$
                .digest(compact.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        }
        catch (NoSuchAlgorithmException e)
        {
            // MD5 is required of every Java platform.
            throw new IllegalStateException(e);
        }
    }

    /**
     * @param hash the hash to find, not {@code null}
     * @return the lines carrying it, in ascending order, never {@code null}
     */
    synchronized List<Integer> linesWithHash(String hash)
    {
        if (linesByHash == null)
        {
            linesByHash = new HashMap<>();
            for (int line = 1; line <= size(); line++)
            {
                linesByHash.computeIfAbsent(hash(line), key -> new ArrayList<>()).add(line);
            }
        }
        return linesByHash.getOrDefault(hash, List.of());
    }

    /**
     * @param line the 1-based line number
     * @return the {@link LineAnchor} of the line, never {@code null}
     */
    synchronized String anchorAt(int line)
    {
        return LineAnchor.of(document(), line);
    }

    /**
     * Finds an anchored line.
     *
     * @param line the 1-based line to search around
     * @param anchor the anchor, not {@code null}
     * @return the line, or one of the refusals of {@link LineAnchor#resolveLine}
     */
    synchronized int resolve(int line, String anchor)
    {
        return LineAnchor.resolveLine(document(), line, anchor);
    }

    private IDocument document()
    {
        if (document == null)
        {
            document = new Document(String.join("\n", lines)); //$NON-NLS-1$
        }
        return document;
    }
}
