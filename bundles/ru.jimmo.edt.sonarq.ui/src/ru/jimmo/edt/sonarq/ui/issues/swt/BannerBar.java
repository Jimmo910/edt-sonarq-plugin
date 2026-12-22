/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Layout;

import ru.jimmo.edt.sonarq.ui.issues.BannerModel;
import ru.jimmo.edt.sonarq.ui.issues.UserCommand;
import ru.jimmo.edt.sonarq.ui.issues.ViewAction;

/** The message above the list. */
final class BannerBar extends Composite
{
    private static final int MARGIN = 10;

    private static final int VERTICAL = 6;

    private static final int GAP = 10;

    /** With less room for the text the links go below it. */
    private static final int MIN_TEXT = 260;

    private final IssueIcons icons;

    private final Consumer<UserCommand> commands;

    private final StyledText text;

    private final List<FlatButton> links = new ArrayList<>();

    private BannerModel model;

    /**
     * @param parent the parent, not {@code null}
     * @param icons the icons, not {@code null}
     * @param commands receives the commands of the links, not {@code null}
     */
    BannerBar(Composite parent, IssueIcons icons, Consumer<UserCommand> commands)
    {
        super(parent, SWT.NONE);
        this.icons = icons;
        this.commands = commands;
        text = TextStyles.readOnly(this, SWT.WRAP);
        setLayout(new Row());
    }

    /**
     * @param newModel what to show, not {@code null}
     */
    void show(BannerModel newModel)
    {
        if (newModel.equals(model))
        {
            return;
        }
        model = newModel;
        text.setText((model.title() + ' ' + model.text()).strip());
        text.setStyleRange(new StyleRange(0, model.title().length(), null, null, SWT.BOLD));
        links.forEach(FlatButton::dispose);
        links.clear();
        for (ViewAction action : model.actions())
        {
            FlatButton link = new FlatButton(this, FlatButton.Kind.LINK, icons);
            link.setTexts(action.label(), action.label());
            link.onPress(() -> commands.accept(action.command()));
            links.add(link);
        }
        layout(true);
    }

    void apply(Palette palette)
    {
        setBackground(palette.banner());
        text.setBackground(palette.banner());
        text.setForeground(palette.text());
    }

    /** The text on the left, the links on the right or below. */
    private final class Row extends Layout
    {
        private int linksWidth()
        {
            return links.stream().mapToInt(link -> link.widthOf(false) + GAP).sum();
        }

        private boolean below(int width)
        {
            return width - 2 * MARGIN - linksWidth() < MIN_TEXT;
        }

        private int textWidth(int width)
        {
            return Math.max(50, width - 2 * MARGIN - (below(width) ? 0 : linksWidth()));
        }

        @Override
        protected Point computeSize(Composite composite, int widthHint, int heightHint, boolean flushCache)
        {
            int width = widthHint != SWT.DEFAULT ? widthHint : composite.getSize().x;
            int height = text.computeSize(textWidth(width), SWT.DEFAULT).y;
            int link = links.isEmpty() ? 0 : links.getFirst().height();
            return new Point(width, 2 * VERTICAL + (below(width) ? height + link : Math.max(height, link)));
        }

        @Override
        protected void layout(Composite composite, boolean flushCache)
        {
            int width = composite.getClientArea().width;
            int textWidth = textWidth(width);
            int height = text.computeSize(textWidth, SWT.DEFAULT).y;
            int link = links.isEmpty() ? 0 : links.getFirst().height();
            boolean below = below(width);
            text.setBounds(MARGIN, VERTICAL + (below ? 0 : Math.max(0, (Math.min(link, height) - height) / 2)),
                textWidth, height);
            int x = below ? MARGIN - 3 : MARGIN + textWidth + GAP;
            for (FlatButton button : links)
            {
                int needed = button.widthOf(false);
                button.setBounds(x, below ? VERTICAL + height : VERTICAL - 2, needed, link);
                x += needed + GAP;
            }
        }
    }
}
