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
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;

import ru.jimmo.edt.sonarq.ui.issues.RefreshProgress;
import ru.jimmo.edt.sonarq.ui.issues.PageModel;
import ru.jimmo.edt.sonarq.ui.issues.UserCommand;
import ru.jimmo.edt.sonarq.ui.issues.ViewAction;

/** A page shown instead of the list: what is going on and what to do. */
final class PagePane extends ScrolledComposite
{
    private static final int MARGIN = 28;

    private static final int NARROW_MARGIN = 14;

    private static final int NARROW = 420;

    private static final int MAX_TEXT = 640;

    private final IssueIcons icons;

    private final Consumer<UserCommand> commands;

    private final List<StyledText> lines = new ArrayList<>();

    private Composite content;

    private ThinProgress progress;

    private Palette palette;

    private PageModel model;

    /**
     * @param parent the parent, not {@code null}
     * @param icons the icons, not {@code null}
     * @param commands receives the commands of the buttons, not {@code null}
     */
    PagePane(Composite parent, IssueIcons icons, Consumer<UserCommand> commands)
    {
        super(parent, SWT.V_SCROLL);
        this.icons = icons;
        this.commands = commands;
        setExpandHorizontal(true);
        setExpandVertical(true);
        addListener(SWT.Resize, _ -> fit());
    }

    /**
     * @param newModel what to show, not {@code null}
     */
    void show(PageModel newModel)
    {
        if (newModel.equals(model))
        {
            return;
        }
        boolean samePage = model != null && progress != null && newModel.progress() != null
            && newModel.title().equals(model.title()) && newModel.actions().equals(model.actions())
            && newModel.lines().size() == model.lines().size();
        model = newModel;
        if (samePage)
        {
            // A running progress must not take the focus away from the button.
            for (int i = 0; i < model.lines().size(); i++)
            {
                lines.get(i).setText(model.lines().get(i));
            }
            progress.show(model.progress());
            fit();
            return;
        }
        rebuild();
    }

    void apply(Palette newPalette)
    {
        palette = newPalette;
        if (model != null)
        {
            rebuild();
        }
    }

    private void rebuild()
    {
        if (content != null)
        {
            content.dispose();
        }
        lines.clear();
        progress = null;
        Color background = palette.base();
        setBackground(background);
        content = new Composite(this, SWT.NONE);
        content.setBackground(background);
        content.setForeground(palette.text());
        GridLayout layout = new GridLayout();
        layout.verticalSpacing = 6;
        content.setLayout(layout);
        StyledText title = text(model.title(), 0);
        title.setFont(Fonts.title(content));
        if (model.progress() != null)
        {
            progress = new ThinProgress(content);
            progress.show(model.progress());
            GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false);
            data.verticalIndent = 6;
            data.heightHint = ThinProgress.HEIGHT;
            progress.setLayoutData(data);
        }
        model.lines().forEach(line -> lines.add(text(line, 0)));
        for (int i = 0; i < model.steps().size(); i++)
        {
            step(i + 1, model.steps().get(i));
        }
        if (!model.actions().isEmpty())
        {
            buttons();
        }
        setContent(content);
        fit();
    }

    private StyledText text(String value, int indent)
    {
        StyledText text = TextStyles.readOnly(content, SWT.WRAP);
        text.setText(value);
        text.setBackground(content.getBackground());
        text.setForeground(palette.text());
        GridData data = new GridData(SWT.FILL, SWT.TOP, true, false);
        data.verticalIndent = indent;
        text.setLayoutData(data);
        return text;
    }

    private void step(int number, PageModel.Step step)
    {
        String start = number + ". "; //$NON-NLS-1$
        String name = start + step.name() + ": "; //$NON-NLS-1$
        StyledText text = text(name + step.value(), number == 1 ? 10 : 0);
        text.setStyleRange(new StyleRange(0, start.length(), null, null, SWT.BOLD));
        text.setStyleRange(new StyleRange(name.length(), step.value().length(), palette.dim(), null));
    }

    private void buttons()
    {
        Composite row = new Composite(content, SWT.NONE);
        row.setBackground(content.getBackground());
        row.setForeground(palette.text());
        RowLayout layout = new RowLayout();
        layout.center = true;
        layout.spacing = 10;
        layout.marginLeft = 0;
        row.setLayout(layout);
        GridData data = new GridData(SWT.FILL, SWT.TOP, true, false);
        data.verticalIndent = 10;
        row.setLayoutData(data);
        for (ViewAction action : model.actions())
        {
            FlatButton button = new FlatButton(row, switch (action.look())
            {
                case PRIMARY -> FlatButton.Kind.PRIMARY;
                case BUTTON -> FlatButton.Kind.PUSH;
                case LINK -> FlatButton.Kind.LINK;
            }, icons);
            button.setTexts(action.label(), action.label());
            button.onPress(() -> commands.accept(action.command()));
        }
    }

    /** Wraps the texts to the width and scrolls when they are higher than the pane. */
    private void fit()
    {
        if (content == null || content.isDisposed())
        {
            return;
        }
        int width = getSize().x;
        int margin = width < NARROW ? NARROW_MARGIN : MARGIN;
        GridLayout layout = (GridLayout)content.getLayout();
        layout.marginLeft = margin;
        layout.marginRight = Math.max(margin, width - margin - MAX_TEXT);
        layout.marginTop = Math.min(margin, 20);
        layout.marginBottom = NARROW_MARGIN;
        Point size = content.computeSize(Math.max(1, width), SWT.DEFAULT);
        setMinSize(0, size.y);
        content.layout(true, true);
    }

    @Override
    public boolean setFocus()
    {
        if (content != null && !content.isDisposed())
        {
            for (Control child : content.getChildren())
            {
                if (child instanceof Composite row && row.getLayout() instanceof RowLayout)
                {
                    return row.setFocus();
                }
            }
        }
        return super.setFocus();
    }

    /**
     * @return the shown page, or {@code null}
     */
    PageModel model()
    {
        return model;
    }

    /** A thin bar; an unknown total is shown by a moving part. */
    static final class ThinProgress extends Canvas
    {
        static final int HEIGHT = 6;

        private static final int STEP_DELAY = 40;

        private RefreshProgress progress = new RefreshProgress(0, 0);

        private int phase = 30;

        private boolean scheduled;

        ThinProgress(Composite parent)
        {
            super(parent, SWT.DOUBLE_BUFFERED | SWT.NO_FOCUS);
            addListener(SWT.Paint, event ->
            {
                Point size = getSize();
                Palette colors = Palette.of(getParent());
                event.gc.setBackground(getParent().getBackground());
                event.gc.fillRectangle(0, 0, size.x, size.y);
                event.gc.setAntialias(SWT.ON);
                event.gc.setBackground(colors.line());
                event.gc.fillRoundRectangle(0, 0, size.x, size.y, size.y, size.y);
                event.gc.setBackground(colors.signal());
                boolean known = progress.total() > 0;
                int width = known
                    ? (int)((long)size.x * Math.min(progress.loaded(), progress.total()) / progress.total())
                    : size.x / 4;
                int x = known ? 0 : (size.x + width) * phase / 100 - width;
                event.gc.fillRoundRectangle(x, 0, width, size.y, size.y, size.y);
                if (!known)
                {
                    schedule();
                }
            });
        }

        void show(RefreshProgress newProgress)
        {
            progress = newProgress;
            redraw();
        }

        /** Every painting plans the next step, so a hidden bar stops and a shown one goes on. */
        private void schedule()
        {
            if (!scheduled)
            {
                scheduled = true;
                getDisplay().timerExec(STEP_DELAY, this::move);
            }
        }

        private void move()
        {
            scheduled = false;
            if (!isDisposed())
            {
                phase = (phase + 1) % 100;
                redraw();
            }
        }

        /** The position of the moving part, for tests. */
        int phase()
        {
            return phase;
        }
    }
}
