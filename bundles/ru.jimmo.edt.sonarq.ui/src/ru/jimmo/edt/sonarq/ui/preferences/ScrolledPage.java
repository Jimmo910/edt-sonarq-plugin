/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Link;

/**
 * The scrolled content of a settings page. The texts are wrapped to the width of the dialog; the page asks for a
 * moderate size, and what does not fit is scrolled.
 */
final class ScrolledPage
{
    private static final int WIDTH = 560;

    private static final int HEIGHT = 460;

    private final Composite outer;

    private final ScrolledComposite scrolled;

    private final Composite content;

    /**
     * @param parent the parent, not {@code null}
     */
    ScrolledPage(Composite parent)
    {
        outer = new Composite(parent, SWT.NONE);
        GridLayout layout = new GridLayout();
        layout.marginWidth = 0;
        layout.marginHeight = 0;
        outer.setLayout(layout);
        scrolled = new ScrolledComposite(outer, SWT.V_SCROLL);
        GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
        data.widthHint = WIDTH;
        data.heightHint = HEIGHT;
        scrolled.setLayoutData(data);
        scrolled.setExpandHorizontal(true);
        scrolled.setExpandVertical(true);
        scrolled.setShowFocusedControl(true);
        content = new Composite(scrolled, SWT.NONE);
        GridLayout inner = new GridLayout();
        inner.marginWidth = 0;
        inner.marginRight = 6;
        inner.verticalSpacing = 10;
        content.setLayout(inner);
        scrolled.setContent(content);
        scrolled.addListener(SWT.Resize, _ -> fit());
    }

    /**
     * @return what the page returns as its control, never {@code null}
     */
    Composite control()
    {
        return outer;
    }

    /**
     * @return the parent for the groups of the page, with one column, never {@code null}
     */
    Composite content()
    {
        return content;
    }

    /** Lays everything out again after a text or the visibility of a part has changed. */
    void reflow()
    {
        content.layout(true, true);
        fit();
    }

    private void fit()
    {
        int width = scrolled.getClientArea().width;
        if (width > 0)
        {
            scrolled.setMinSize(0, content.computeSize(width, SWT.DEFAULT).y);
            content.layout(true, true);
        }
    }

    /**
     * Creates a titled group with a grid.
     *
     * @param title the title, not {@code null}
     * @param columns the number of columns
     * @return the group, never {@code null}
     */
    Group group(String title, int columns)
    {
        Group group = new Group(content, SWT.NONE);
        group.setText(title);
        group.setLayout(new GridLayout(columns, false));
        group.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
        return group;
    }

    /**
     * Adds a wrapped text over the whole width of a grid.
     *
     * @param parent a composite with a grid, not {@code null}
     * @param text the text, not {@code null}
     * @return the label, never {@code null}
     */
    static Label hint(Composite parent, String text)
    {
        Label label = new Label(parent, SWT.WRAP);
        label.setText(text);
        label.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, columns(parent), 1));
        return label;
    }

    static int columns(Composite parent)
    {
        return ((GridLayout)parent.getLayout()).numColumns;
    }

    /** A part of a group that is shown on request. */
    final class Details
    {
        private final Link link;

        private final Composite area;

        private final String showText;

        private final String hideText;

        /**
         * @param parent a composite with a grid, not {@code null}
         * @param showText the link that shows the part, not {@code null}
         * @param hideText the link that hides it, not {@code null}
         * @param columns the number of columns of the part
         */
        Details(Composite parent, String showText, String hideText, int columns)
        {
            this.showText = showText;
            this.hideText = hideText;
            link = new Link(parent, SWT.NONE);
            link.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, ScrolledPage.columns(parent), 1));
            link.addListener(SWT.Selection, _ -> show(!isShown()));
            area = new Composite(parent, SWT.NONE);
            GridLayout layout = new GridLayout(columns, false);
            layout.marginWidth = 0;
            layout.marginHeight = 0;
            area.setLayout(layout);
            area.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, ScrolledPage.columns(parent), 1));
            show(false);
        }

        /**
         * @return the parent for the content, never {@code null}
         */
        Composite area()
        {
            return area;
        }

        boolean isShown()
        {
            return !((GridData)area.getLayoutData()).exclude;
        }

        void show(boolean shown)
        {
            ((GridData)area.getLayoutData()).exclude = !shown;
            area.setVisible(shown);
            link.setText("<a>" + (shown ? hideText : showText) + "</a>"); //$NON-NLS-1$ //$NON-NLS-2$
            reflow();
        }
    }
}
