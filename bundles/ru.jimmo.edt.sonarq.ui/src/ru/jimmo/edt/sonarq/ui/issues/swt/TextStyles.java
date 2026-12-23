/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.widgets.Composite;

import ru.jimmo.edt.sonarq.ui.issues.TextBlock;

/** Shows formatted text in read-only text widgets. */
final class TextStyles
{
    private static final int PARAGRAPH_GAP = 7;

    private static final int CODE_INDENT = 8;

    /** The key of the wanted colours in a text. */
    private static final String COLOURS = "ru.jimmo.edt.sonarq.colours"; //$NON-NLS-1$

    private TextStyles()
    {
    }

    /**
     * @param parent the parent, not {@code null}
     * @param style additional style bits
     * @return a text the user can select and copy but not edit, never {@code null}
     */
    static StyledText readOnly(Composite parent, int style)
    {
        StyledText text = new StyledText(parent, SWT.READ_ONLY | SWT.MULTI | style);
        text.setEditable(false);
        text.setCaret(null);
        text.addListener(SWT.Paint, _ -> keepColours(text));
        return text;
    }

    /**
     * Sets the colours of a text made by {@link #readOnly}.
     *
     * @param text the widget, not {@code null}
     * @param background its background, not {@code null}
     * @param foreground its foreground, not {@code null}
     */
    static void colour(StyledText text, Color background, Color foreground)
    {
        text.setData(COLOURS, new Color[] { background, foreground });
        text.setBackground(background);
        text.setForeground(foreground);
    }

    /** The dark theme of EDT gives every text the colours of an editor again when another part becomes active. */
    private static void keepColours(StyledText text)
    {
        if (text.getData(COLOURS) instanceof Color[] wanted
            && !(wanted[0].equals(text.getBackground()) && wanted[1].equals(text.getForeground())))
        {
            text.getDisplay().asyncExec(() ->
            {
                if (!text.isDisposed() && text.getData(COLOURS) instanceof Color[] current)
                {
                    colour(text, current[0], current[1]);
                }
            });
        }
    }

    /**
     * Shows a rule description.
     *
     * @param text the widget, not {@code null}
     * @param notes the lines before the description, in the colour of secondary text, not {@code null}
     * @param blocks the description, not {@code null}
     * @param palette the colours, not {@code null}
     */
    static void show(StyledText text, List<String> notes, List<TextBlock> blocks, Palette palette)
    {
        StringBuilder content = new StringBuilder();
        List<StyleRange> ranges = new ArrayList<>();
        Font code = Fonts.code();
        for (String note : notes)
        {
            content.append(content.isEmpty() ? "" : "\n"); //$NON-NLS-1$ //$NON-NLS-2$
            ranges.add(new StyleRange(content.length(), note.length(), palette.dim(), null));
            content.append(note);
        }
        for (TextBlock block : blocks)
        {
            content.append(content.isEmpty() ? "" : "\n"); //$NON-NLS-1$ //$NON-NLS-2$
            StyleRange range = new StyleRange(content.length(), block.text().length(), null, null);
            range.fontStyle = block.kind() == TextBlock.Kind.HEADING ? SWT.BOLD : SWT.NORMAL;
            range.font = block.kind() == TextBlock.Kind.CODE ? code : null;
            ranges.add(range);
            content.append(block.text());
        }
        text.setText(content.toString());
        text.setStyleRanges(ranges.toArray(StyleRange[]::new));
        int line = notes.size();
        for (TextBlock block : blocks)
        {
            int lines = (int)block.text().chars().filter(character -> character == '\n').count() + 1;
            if (line > 0)
            {
                text.setLineVerticalIndent(line, PARAGRAPH_GAP);
            }
            if (block.kind() == TextBlock.Kind.CODE)
            {
                text.setLineBackground(line, lines, palette.shade());
                text.setLineIndent(line, lines, CODE_INDENT);
                text.setLineWrapIndent(line, lines, 3 * CODE_INDENT);
            }
            line += lines;
        }
        text.setTopIndex(0);
    }
}
