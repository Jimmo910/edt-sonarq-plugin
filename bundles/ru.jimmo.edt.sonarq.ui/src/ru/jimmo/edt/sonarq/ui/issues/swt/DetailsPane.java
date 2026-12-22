/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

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

/** Everything about the selected issue. The buttons stay visible however long the description is. */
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

    private final FlatButton back;

    private final Label title;

    private final Label module;

    private final Label facts;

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
        module = new Label(this, SWT.WRAP);
        facts = new Label(this, SWT.WRAP);
        description = TextStyles.readOnly(this, SWT.WRAP | SWT.V_SCROLL);
        description.setAlwaysShowScrollBars(false);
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
        setLabel(title, details.title());
        setLabel(module, details.module());
        setLabel(facts, details.facts());
        TextStyles.show(description, details.description(), Palette.of(this));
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
        setLabel(title, ""); //$NON-NLS-1$
        setLabel(module, IssuesMessages.Details_Empty);
        setLabel(facts, ""); //$NON-NLS-1$
        description.setText(""); //$NON-NLS-1$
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
        for (Control control : new Control[] { this, title, module, facts, description, buttons })
        {
            control.setBackground(palette.base());
        }
        setForeground(palette.text());
        title.setForeground(palette.text());
        module.setForeground(palette.dim());
        facts.setForeground(palette.dim());
        description.setForeground(palette.text());
        buttons.setForeground(palette.text());
        if (details != null)
        {
            TextStyles.show(description, details.description(), palette);
        }
    }

    private static void setLabel(Label label, String text)
    {
        label.setText(text.replace("&", "&&")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /** The parts one below another; the description gives way when there is not enough room. */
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
            int y = back.getVisible() ? GAP : MARGIN - 2;
            if (back.getVisible())
            {
                back.setBounds(MARGIN - 3, y, back.widthOf(false), back.height());
                y += back.height() + 2;
            }
            y = place(title, y, width, 2);
            y = place(module, y, width, 2);
            y = place(facts, y, width, GAP + 2);
            int buttonsHeight = buttons.computeSize(width, SWT.DEFAULT).y;
            int room = area.height - y - buttonsHeight - GAP - MARGIN;
            int wanted = description.getCharCount() == 0 ? 0 : description.computeSize(width, SWT.DEFAULT).y;
            int height = Math.max(0, Math.min(wanted, room));
            description.setBounds(MARGIN, y, width, height);
            if (height < wanted)
            {
                height = wholeLines(height);
                description.setSize(width, height);
            }
            buttons.setBounds(MARGIN, y + height + GAP + 2, width, buttonsHeight);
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

        private int place(Label label, int y, int width, int gap)
        {
            int height = label.getText().isEmpty() ? 0 : label.computeSize(width, SWT.DEFAULT).y;
            label.setBounds(MARGIN, y, width, height);
            return height == 0 ? y : y + height + gap;
        }
    }
}
