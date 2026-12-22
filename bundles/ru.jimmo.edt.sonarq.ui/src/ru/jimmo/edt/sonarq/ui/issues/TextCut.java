/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.function.ToIntFunction;

/** Shortens a text to a width, as the native controls do not do it on every system. */
public final class TextCut
{
    private static final String ELLIPSIS = "\u2026"; //$NON-NLS-1$

    private TextCut()
    {
    }

    /**
     * @param text the text, not {@code null}
     * @param width the available width
     * @param measure gives the width of a text, not {@code null}
     * @return the text itself when it fits, otherwise its beginning with an ellipsis; empty when not even the
     *     ellipsis fits
     */
    public static String cut(String text, int width, ToIntFunction<String> measure)
    {
        if (text.isEmpty() || measure.applyAsInt(text) <= width)
        {
            return text;
        }
        if (measure.applyAsInt(ELLIPSIS) > width)
        {
            return ""; //$NON-NLS-1$
        }
        int fits = 0;
        int tooLong = text.length();
        while (tooLong - fits > 1)
        {
            int middle = (fits + tooLong) / 2;
            if (measure.applyAsInt(text.substring(0, middle).stripTrailing() + ELLIPSIS) <= width)
            {
                fits = middle;
            }
            else
            {
                tooLong = middle;
            }
        }
        int end = fits > 0 && Character.isHighSurrogate(text.charAt(fits - 1)) ? fits - 1 : fits;
        return text.substring(0, end).stripTrailing() + ELLIPSIS;
    }
}
