/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.merge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.TextRange;
import ru.jimmo.edt.sonarq.core.suppress.LineAnchor;

/** Finds the places of issues of one text in another version of that text. */
final class Relocator
{
    private final SourceText from;

    private final SourceText to;

    private final LineMap map;

    /** The changed lines of the new text by their text without spaces; lazy. */
    private Map<String, List<Integer>> changedLines;

    /**
     * @param from the text the issues were reported on, not {@code null}
     * @param to the text to find them in, not {@code null}
     */
    Relocator(SourceText from, SourceText to)
    {
        this.from = from;
        this.to = to;
        this.map = new LineMap(from, to);
    }

    /**
     * @return the text the issues were reported on, never {@code null}
     */
    SourceText from()
    {
        return from;
    }

    /**
     * @return the line map, never {@code null}
     */
    LineMap map()
    {
        return map;
    }

    /**
     * Finds an issue's place by the text diff. A line that was cut and pasted elsewhere counts as moved only
     * when it is unique and its neighbours moved along; with any other copy the place is unknown.
     *
     * @param issue the issue with a line of the old text, not {@code null}
     * @return the placement, never {@code null}
     */
    Placement place(SonarIssue issue)
    {
        int line = issue.line();
        if (line <= 0)
        {
            return Placement.file(issue);
        }
        if (!from.has(line))
        {
            return Placement.unknown(issue);
        }
        int newLine = map.newLineOf(line);
        if (newLine > 0)
        {
            return Placement.line(moved(issue, newLine));
        }
        List<Integer> copies = changedLines().getOrDefault(from.compact(line), List.of());
        if (copies.size() == 1 && to.resolve(copies.get(0), from.anchorAt(line)) == copies.get(0))
        {
            return Placement.line(moved(issue, copies.get(0)));
        }
        return copies.isEmpty() && map.isDeleted(line) ? Placement.deleted(issue) : Placement.unknown(issue);
    }

    /**
     * Finds an issue's place without the text it was reported on. The server's line hash has to match exactly
     * one line, and that line has to be confirmed: by the neighbours recorded in the {@link LineAnchor}, or,
     * when there is no anchor, by the unchanged line number.
     *
     * @param issue the issue with the line the server reported, not {@code null}
     * @param text the current text, not {@code null}
     * @return the placement, never {@code null}
     */
    static Placement placeByEvidence(SonarIssue issue, SourceText text)
    {
        if (issue.line() <= 0)
        {
            return Placement.file(issue);
        }
        boolean hashed = !issue.lineHash().isEmpty();
        boolean anchored = !issue.lineAnchor().isEmpty();
        if (!hashed && !anchored)
        {
            return Placement.unknown(issue);
        }
        int line = anchored ? text.resolve(issue.line(), issue.lineAnchor()) : issue.line();
        if (!LineAnchor.isResolved(line) || hashed && !text.linesWithHash(issue.lineHash()).equals(List.of(line)))
        {
            return Placement.unknown(issue);
        }
        return Placement.line(issue.movedTo(line, null, text.anchorAt(line)));
    }

    private Map<String, List<Integer>> changedLines()
    {
        if (changedLines == null)
        {
            changedLines = new HashMap<>();
            for (int line = 1; line <= to.size(); line++)
            {
                if (map.isChanged(line) && !to.line(line).isBlank())
                {
                    changedLines.computeIfAbsent(to.compact(line), key -> new ArrayList<>()).add(line);
                }
            }
        }
        return changedLines;
    }

    private SonarIssue moved(SonarIssue issue, int newLine)
    {
        return issue.movedTo(newLine, moved(issue.range(), issue.line(), newLine), to.anchorAt(newLine));
    }

    /**
     * Moves a range along with its line.
     *
     * @param range the range in the old text, may be {@code null}
     * @param line the line of the issue in the old text
     * @param newLine the line of the issue in the new text
     * @return the range in the new text, or {@code null} when the text inside it changed
     */
    private TextRange moved(TextRange range, int line, int newLine)
    {
        if (range == null || range.startLine() != line || !from.has(range.endLine()))
        {
            return null;
        }
        int newEnd = range.endLine() == line ? newLine : map.newLineOf(range.endLine());
        if (newEnd < newLine || !sameText(line, newLine) || !sameText(range.endLine(), newEnd))
        {
            return null;
        }
        return new TextRange(newLine, moved(range.startColumn(), line, newLine), newEnd,
            moved(range.endColumn(), range.endLine(), newEnd));
    }

    private boolean sameText(int line, int newLine)
    {
        return from.line(line).strip().equals(to.line(newLine).strip());
    }

    private int moved(int column, int line, int newLine)
    {
        int shifted = column + to.indent(newLine) - from.indent(line);
        return Math.clamp(shifted, 0, to.line(newLine).length());
    }
}
