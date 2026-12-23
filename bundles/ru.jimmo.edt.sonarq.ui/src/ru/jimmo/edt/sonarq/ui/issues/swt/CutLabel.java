/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleControlAdapter;
import org.eclipse.swt.accessibility.AccessibleControlEvent;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;

import ru.jimmo.edt.sonarq.ui.issues.HeaderModel.Dot;
import ru.jimmo.edt.sonarq.ui.issues.TextCut;

/** One line of secondary text, cut with an ellipsis, with the full text in the tooltip. */
final class CutLabel extends Canvas
{
    /** The width of the dot with the gap after it. */
    static final int DOT_WIDTH = 15;

    private static final int DOT_SIZE = 8;

    private String text = ""; //$NON-NLS-1$

    /** Replaces a text that does not fit, {@code null} when there is no shorter one. */
    private String shortText;

    private String fullText = ""; //$NON-NLS-1$

    private Dot dot = Dot.NONE;

    /**
     * @param parent the parent, not {@code null}
     */
    CutLabel(Composite parent)
    {
        super(parent, SWT.DOUBLE_BUFFERED | SWT.NO_FOCUS);
        addListener(SWT.Paint, event -> paint(event.gc));
        getAccessible().addAccessibleListener(new AccessibleAdapter()
        {
            @Override
            public void getName(AccessibleEvent event)
            {
                event.result = fullText;
            }
        });
        getAccessible().addAccessibleControlListener(new AccessibleControlAdapter()
        {
            @Override
            public void getRole(AccessibleControlEvent event)
            {
                event.detail = ACC.ROLE_LABEL;
            }
        });
    }

    /**
     * @param shown the text to draw, not {@code null}
     * @param full the text of the tooltip and for screen readers, not {@code null}
     * @param newDot the dot before the text, not {@code null}
     */
    void setText(String shown, String full, Dot newDot)
    {
        text = shown;
        fullText = full;
        dot = newDot;
        setToolTipText(full.isEmpty() ? null : full.replace("&", "&&")); //$NON-NLS-1$ //$NON-NLS-2$
        redraw();
    }

    /**
     * @param full the text, not {@code null}
     * @param brief the text to draw when the full one does not fit, not {@code null}
     * @param hint the text of the tooltip and for screen readers, not {@code null}
     */
    void setTexts(String full, String brief, String hint)
    {
        setText(full, hint, Dot.NONE);
        shortText = brief;
    }

    String text()
    {
        return text;
    }

    int widthOf(String value)
    {
        GC gc = new GC(this);
        try
        {
            return dotWidth() + (value.isEmpty() ? 0 : gc.textExtent(value).x + 1);
        }
        finally
        {
            gc.dispose();
        }
    }

    private int dotWidth()
    {
        return dot == Dot.NONE ? 0 : DOT_WIDTH;
    }

    @Override
    public Point computeSize(int widthHint, int heightHint, boolean changed)
    {
        GC gc = new GC(this);
        int height = gc.getFontMetrics().getHeight() + 2;
        gc.dispose();
        return new Point(widthHint != SWT.DEFAULT ? widthHint : widthOf(text),
            heightHint != SWT.DEFAULT ? heightHint : height);
    }

    private void paint(GC gc)
    {
        Point size = getSize();
        gc.setBackground(getParent().getBackground());
        gc.fillRectangle(0, 0, size.x, size.y);
        Palette palette = Palette.of(getParent());
        gc.setForeground(palette.dim());
        String shown = shortText != null && widthOf(text) > size.x ? shortText : text;
        String cut = TextCut.cut(shown, size.x - dotWidth(), part -> gc.textExtent(part).x);
        gc.drawText(cut, dotWidth(), (size.y - gc.getFontMetrics().getHeight()) / 2, true);
        // After the text: on Windows smooth drawing moves a text down, and its lower part is cut off.
        if (dot != Dot.NONE)
        {
            gc.setAntialias(SWT.ON);
            gc.setBackground(color(palette));
            gc.fillOval(1, (size.y - DOT_SIZE) / 2, DOT_SIZE, DOT_SIZE);
        }
    }

    private Color color(Palette palette)
    {
        return switch (dot)
        {
            case GOOD -> palette.good();
            case WARNING -> palette.warning();
            case BUSY -> palette.signal();
            case NONE -> palette.dim();
        };
    }
}
