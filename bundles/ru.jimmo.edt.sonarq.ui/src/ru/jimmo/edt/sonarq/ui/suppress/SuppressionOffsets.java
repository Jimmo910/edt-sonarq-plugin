/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.suppress;

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;

import ru.jimmo.edt.sonarq.core.suppress.BslSuppression;

/**
 * How character offsets move when a line is wrapped in a pair of suppression comments.
 *
 * @param codeStart the offset the wrapped line started at before
 * @param codeLength the length of the wrapped line with its delimiter
 * @param offLength the length of the comment line above it with its delimiter
 * @param onLength the length of the comment line below it with its delimiter
 */
record SuppressionOffsets(int codeStart, int codeLength, int offLength, int onLength)
{
    /**
     * Reads the lengths from the text after the edit.
     *
     * @param document the text with the comments, not {@code null}
     * @param codeLine the 1-based line that was wrapped, as it was before the edit
     * @param ruleKey the suppressed rule, not {@code null}
     * @return the offsets, or {@code null} when the text does not have the comments there
     */
    static SuppressionOffsets of(IDocument document, int codeLine, String ruleKey)
    {
        try
        {
            int off = codeLine - 1;
            int start = document.getLineOffset(off);
            int offLength = document.getLineLength(off);
            if (!document.get(start, offLength).strip().equals(BslSuppression.offComment(ruleKey)))
            {
                return null;
            }
            return new SuppressionOffsets(start, document.getLineLength(off + 1), offLength,
                document.getLineLength(off + 2));
        }
        catch (BadLocationException e)
        {
            return null;
        }
    }

    /**
     * @param offset the offset of a character before the edit
     * @return its offset after the edit
     */
    int shift(int offset)
    {
        if (offset < codeStart)
        {
            return offset;
        }
        return offset < codeStart + codeLength ? offset + offLength : offset + offLength + onLength;
    }

    /**
     * @param start the start of a piece of text before the edit
     * @param end its end before the edit
     * @return the end after the edit; like the start, it sticks to the text of the piece
     */
    int shiftEnd(int start, int end)
    {
        return end > start ? shift(end - 1) + 1 : shift(end);
    }
}
