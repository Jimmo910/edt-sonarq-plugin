/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.List;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Layout;

import ru.jimmo.edt.sonarq.ui.issues.IssueDetails;
import ru.jimmo.edt.sonarq.ui.issues.IssuesMessages;

/** Everything about the selected issue. The title and the buttons stay, the text below them scrolls in a low pane. */
final class DetailsPane extends Composite
{
    /** The buttons of the pane. */
    enum Command
    {
        /** Opens the code. */
        OPEN,
        /** Suppresses the issue. */
        SUPPRESS,
        /** Opens the full description of the rule. */
        RULE,
        /** Returns to the list. */
        BACK
    }

    private static final int MARGIN = 14;

    private static final int GAP = 6;

    /** In a lower pane the way back is beside the title, to leave more room for the text. */
    private static final int LOW = 200;

    private final FlatButton back;

    private final Label title;

    /** The module, the facts and the description of the rule. */
    private final StyledText description;

    private final Composite buttons;

    private final FlatButton open;

    private final FlatButton suppress;

    private final FlatButton rule;

    private IssueDetails details;

    /**
     * @param parent the parent, not {@code null}
     * @param icons the icons, not {@code null}
     * @param commands receives the pressed buttons, not {@code null}
     */
    DetailsPane(Composite parent, IssueIcons icons, Consumer<Command> commands)
    {
        super(parent, SWT.NONE);
        back = button(this, FlatButton.Kind.LINK, IssuesMessages.Details_Back, icons, commands, Command.BACK);
        title = new Label(this, SWT.WRAP);
        title.setFont(Fonts.bold(this));
        buttons = new Composite(this, SWT.NONE);
        RowLayout row = new RowLayout();
        row.marginLeft = 0;
        row.marginRight = 0;
        row.marginTop = 0;
        row.marginBottom = 0;
        row.spacing = GAP;
        buttons.setLayout(row);
        open = button(buttons, FlatButton.Kind.PRIMARY, IssuesMessages.Action_OpenLine, icons, commands,
            Command.OPEN);
        suppress = button(buttons, FlatButton.Kind.PUSH, IssuesMessages.Action_Suppress, icons, commands,
            Command.SUPPRESS);
        rule = button(buttons, FlatButton.Kind.PUSH, IssuesMessages.Action_Rule, icons, commands, Command.RULE);
        description = TextStyles.readOnly(this, SWT.WRAP | SWT.V_SCROLL);
        description.setAlwaysShowScrollBars(false);
        setLayout(new Column());
        offerBack(false);
        clear();
    }

    private static FlatButton button(Composite parent, FlatButton.Kind kind, String text, IssueIcons icons,
        Consumer<Command> commands, Command command)
    {
        FlatButton button = new FlatButton(parent, kind, icons);
        button.setTexts(text, text);
        button.onPress(() -> commands.accept(command));
        return button;
    }

    /**
     * @param newDetails the selected issue, not {@code null}
     */
    void show(IssueDetails newDetails)
    {
        if (newDetails.equals(details))
        {
            return;
        }
        details = newDetails;
        title.setText(details.title().replace("&", "&&")); //$NON-NLS-1$ //$NON-NLS-2$
        showText(Palette.of(this));
        open.setTexts(details.openLabel(), details.openLabel());
        open.setEnabled(details.canOpen());
        suppress.setEnabled(details.canSuppress());
        rule.setEnabled(true);
        buttons.setVisible(true);
        layout(true, true);
    }

    /** Shows that no issue is selected. */
    void clear()
    {
        details = null;
        title.setText(""); //$NON-NLS-1$
        showText(Palette.of(this));
        buttons.setVisible(false);
        layout(true, true);
    }

    void offerBack(boolean offered)
    {
        back.setVisible(offered);
        layout(true);
    }

    boolean focusOpen()
    {
        return open.isEnabled() && open.setFocus();
    }

    void apply(Palette palette)
    {
        for (Control control : new Control[] { this, title, buttons })
        {
            control.setBackground(palette.base());
        }
        setForeground(palette.text());
        title.setForeground(palette.text());
        TextStyles.colour(description, palette.base(), palette.text());
        buttons.setForeground(palette.text());
        showText(palette);
    }

    private void showText(Palette palette)
    {
        if (details == null)
        {
            TextStyles.show(description, List.of(IssuesMessages.Details_Empty), List.of(), palette);
        }
        else
        {
            TextStyles.show(description, List.of(details.module(), details.facts()), details.description(), palette);
        }
    }

    /** The parts one below another; the text gives way when there is not enough room. */
    private final class Column extends Layout
    {
        @Override
        protected Point computeSize(Composite composite, int widthHint, int heightHint, boolean flushCache)
        {
            return new Point(widthHint != SWT.DEFAULT ? widthHint : 0, heightHint != SWT.DEFAULT ? heightHint : 0);
        }

        @Override
        protected void layout(Composite composite, boolean flushCache)
        {
            Rectangle area = composite.getClientArea();
            int width = Math.max(1, area.width - 2 * MARGIN);
            int titleWidth = width;
            int y = back.getVisible() ? GAP : MARGIN - 2;
            if (back.getVisible())
            {
                int backWidth = back.widthOf(false);
                boolean low = area.height < LOW && width > 2 * backWidth;
                back.setBounds(low ? area.width - MARGIN - backWidth : MARGIN - 3, y, backWidth, back.height());
                titleWidth -= low ? backWidth + GAP : 0;
                // The text of the link has a margin of its own.
                y += low ? 3 : back.height() + 2;
            }
            title.setVisible(details != null);
            if (details != null)
            {
                int titleHeight = title.computeSize(titleWidth, SWT.DEFAULT).y;
                title.setBounds(MARGIN, y, titleWidth, titleHeight);
                y += titleHeight + GAP;
                int buttonsHeight = buttons.computeSize(width, SWT.DEFAULT).y;
                buttons.setBounds(MARGIN, y, width, buttonsHeight);
                y += buttonsHeight + GAP + 2;
            }
            int wanted = description.computeSize(width, SWT.DEFAULT).y;
            int height = Math.max(0, Math.min(wanted, area.height - y - GAP));
            description.setBounds(MARGIN, y, width, height);
            if (height < wanted)
            {
                description.setSize(width, wholeLines(height));
            }
        }

        /** The height of the lines at the beginning of the text that fit completely. */
        private int wholeLines(int room)
        {
            int fits = 0;
            int cut = description.getCharCount();
            while (fits < cut)
            {
                int middle = (fits + cut) / 2;
                if (bottom(middle) <= room)
                {
                    fits = middle + 1;
                }
                else
                {
                    cut = middle;
                }
            }
            return fits == 0 ? 0 : bottom(fits - 1);
        }

        /** The end of the line a character is in, from the beginning of the text. */
        private int bottom(int offset)
        {
            Rectangle bounds = description.getTextBounds(offset, offset);
            return bounds.y + bounds.height + description.getTopPixel();
        }
    }
}
