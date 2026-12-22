/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Control;

/**
 * The colours of the view, derived from the actual colours of a control, so that they fit any theme. Only the
 * Sonar accent and the state colours are our own.
 *
 * @param background the background of the control, not {@code null}
 * @param foreground the text of the control, not {@code null}
 * @param selection the selection of the system, not {@code null}
 * @param systemLink the links of the system, not {@code null}
 */
record Palette(RGB background, RGB foreground, RGB selection, RGB systemLink)
{
    /** The contrast a text needs. */
    static final double TEXT_CONTRAST = 4.5;

    /** The contrast a shape needs. */
    static final double SHAPE_CONTRAST = 3;

    private static final RGB WHITE = new RGB(255, 255, 255);

    private static final RGB BLACK = new RGB(0, 0, 0);

    private static final RGB SONAR_LIGHT = new RGB(0x0b, 0x6e, 0x67);

    private static final RGB SONAR_DARK = new RGB(0x3f, 0xc7, 0xbc);

    private static final RGB GOOD = new RGB(0x2b, 0x93, 0x48);

    private static final RGB WARNING = new RGB(0xc7, 0x77, 0x00);

    private static final RGB BANNER = new RGB(0xf5, 0xb9, 0x2e);

    /**
     * @param control the control to take the colours from, not {@code null}
     * @return the palette, never {@code null}
     */
    static Palette of(Control control)
    {
        RGB background = control.getBackground().getRGB();
        RGB foreground = control.getForeground().getRGB();
        if (contrast(background, foreground) < TEXT_CONTRAST)
        {
            foreground = isDark(background) ? WHITE : BLACK;
        }
        return new Palette(background, foreground,
            control.getDisplay().getSystemColor(SWT.COLOR_LIST_SELECTION).getRGB(),
            control.getDisplay().getSystemColor(SWT.COLOR_LINK_FOREGROUND).getRGB());
    }

    boolean dark()
    {
        return isDark(background);
    }

    /** The background of the bars around the list. */
    Color bar()
    {
        return color(mix(background, foreground, 0.025));
    }

    /** The background of the list and of the pages. */
    Color base()
    {
        return color(background);
    }

    Color text()
    {
        return color(foreground);
    }

    /** Secondary text. */
    Color dim()
    {
        return color(readable(mix(foreground, background, 0.35)));
    }

    /** Lines between the parts of the view. */
    Color line()
    {
        return color(mix(background, foreground, 0.13));
    }

    /** The frames of buttons. */
    Color frame()
    {
        return color(mix(background, foreground, 0.27));
    }

    /** The background of the titles of groups and of code. */
    Color shade()
    {
        return color(mix(background, foreground, 0.045));
    }

    /** The background of buttons, which lie on a bar. */
    Color raised()
    {
        return color(dark() ? mix(background, foreground, 0.05) : mix(background, WHITE, 0.8));
    }

    Color hover()
    {
        return color(mix(background, foreground, 0.08));
    }

    Color pressed()
    {
        return color(mix(background, foreground, 0.16));
    }

    /** The background of the open tab. */
    Color chosen()
    {
        return color(mix(background, selection, 0.18));
    }

    /** The ring of the keyboard focus, the progress and the dot of a running action. */
    Color signal()
    {
        return color(readable(selection, SHAPE_CONTRAST));
    }

    /** The main button. */
    Color accent()
    {
        return color(selection);
    }

    Color accentText()
    {
        return color(contrast(selection, WHITE) >= SHAPE_CONTRAST ? WHITE : BLACK);
    }

    Color link()
    {
        return color(readable(systemLink));
    }

    /** Issues found by the live analysis. */
    Color sonar()
    {
        return color(readable(dark() ? SONAR_DARK : SONAR_LIGHT));
    }

    Color good()
    {
        return color(GOOD);
    }

    Color warning()
    {
        return color(WARNING);
    }

    Color banner()
    {
        return color(mix(background, BANNER, dark() ? 0.22 : 0.16));
    }

    /** Moves a colour towards the text colour until it can be read on the background. */
    private RGB readable(RGB wanted)
    {
        return readable(wanted, TEXT_CONTRAST);
    }

    private RGB readable(RGB wanted, double needed)
    {
        RGB result = wanted;
        for (double share = 0.1; share <= 1 && contrast(result, background) < needed; share += 0.1)
        {
            result = mix(wanted, foreground, share);
        }
        return result;
    }

    private static Color color(RGB rgb)
    {
        return new Color(rgb);
    }

    static RGB mix(RGB from, RGB to, double share)
    {
        return new RGB((int)Math.round(from.red + (to.red - from.red) * share),
            (int)Math.round(from.green + (to.green - from.green) * share),
            (int)Math.round(from.blue + (to.blue - from.blue) * share));
    }

    static boolean isDark(RGB rgb)
    {
        return luminance(rgb) < 0.18;
    }

    /** The contrast ratio of two colours as WCAG defines it, from 1 to 21. */
    static double contrast(RGB first, RGB second)
    {
        double a = luminance(first);
        double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(RGB rgb)
    {
        return 0.2126 * linear(rgb.red) + 0.7152 * linear(rgb.green) + 0.0722 * linear(rgb.blue);
    }

    private static double linear(int channel)
    {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
