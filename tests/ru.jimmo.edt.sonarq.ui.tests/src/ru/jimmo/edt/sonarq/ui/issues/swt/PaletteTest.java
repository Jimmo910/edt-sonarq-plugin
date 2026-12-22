/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import static org.junit.Assert.assertTrue;

import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.RGB;
import org.junit.Test;

/** Texts can be read in light and dark themes. */
public class PaletteTest
{
    private static final RGB BLUE = new RGB(47, 115, 201);

    @Test
    public void textsAreReadableOnLightAndDarkBackgrounds()
    {
        RGB[][] themes = { { new RGB(255, 255, 255), new RGB(0, 0, 0) },
            { new RGB(47, 47, 47), new RGB(238, 238, 238) }, { new RGB(30, 31, 34), new RGB(190, 190, 190) },
            { new RGB(236, 236, 236), new RGB(30, 30, 30) } };
        for (RGB[] theme : themes)
        {
            Palette palette = new Palette(theme[0], theme[1], BLUE, new RGB(0, 0, 200));
            for (Color color : new Color[] { palette.dim(), palette.link(), palette.sonar(), palette.text() })
            {
                assertTrue(theme[0] + " " + color,
                    Palette.contrast(theme[0], color.getRGB()) >= Palette.TEXT_CONTRAST);
            }
            assertTrue(Palette.contrast(theme[0], palette.signal().getRGB()) >= Palette.SHAPE_CONTRAST);
            assertTrue(Palette.contrast(palette.text().getRGB(), palette.banner().getRGB()) >= Palette.TEXT_CONTRAST);
        }
    }
}
