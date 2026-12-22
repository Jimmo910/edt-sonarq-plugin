/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.function.Consumer;

import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.text.AbstractInformationControl;
import org.eclipse.jface.text.IInformationControlCreator;
import org.eclipse.jface.text.IInformationControlExtension2;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.Shell;

import ru.jimmo.edt.sonarq.ui.Messages;

/** The window of {@link SonarTextHover}: for each issue its source, severity, message and actions. */
final class SonarHoverControl extends AbstractInformationControl implements IInformationControlExtension2
{
    /** More issues at one place are only counted. */
    private static final int LIMIT = 4;

    private static final int WIDTH = 520;

    private Composite body;

    private boolean filled;

    /**
     * @param parent the parent shell, not {@code null}
     */
    SonarHoverControl(Shell parent)
    {
        super(parent, false);
        create();
    }

    @Override
    protected void createContent(Composite parent)
    {
        body = new Composite(parent, SWT.NONE);
        GridLayoutFactory.fillDefaults().margins(10, 8).spacing(5, 6).numColumns(3).applyTo(body);
    }

    @Override
    public void setInput(Object input)
    {
        for (Control child : body.getChildren())
        {
            child.dispose();
        }
        filled = false;
        if (input instanceof HoverContent content)
        {
            try
            {
                fill(content);
                applyColors(body, body.getParent());
                body.layout(true, true);
                filled = true;
            }
            catch (RuntimeException | LinkageError e)
            {
                FailureLog.log(SonarHoverControl.class, e);
            }
        }
    }

    @Override
    public boolean hasContents()
    {
        return filled;
    }

    @Override
    public Point computeSizeHint()
    {
        Point limits = getSizeConstraints();
        int width = limits != null && limits.x != SWT.DEFAULT ? Math.min(limits.x, WIDTH) : WIDTH;
        // The height is not limited: the actions at the bottom must stay reachable.
        return getShell().computeSize(width, SWT.DEFAULT, true);
    }

    /** Lets the mouse move into the window, which is needed to use the actions. */
    @Override
    public IInformationControlCreator getInformationPresenterControlCreator()
    {
        return SonarHoverControl::new;
    }

    private void fill(HoverContent content)
    {
        int shown = Math.min(content.issues().size(), LIMIT);
        for (int index = 0; index < shown; index++)
        {
            if (index > 0)
            {
                addSeparator();
            }
            addIssue(content.issues().get(index));
        }
        if (content.issues().size() > shown)
        {
            addText(NLS.bind(Messages.IssueHover_More, content.issues().size() - shown));
        }
        if (!content.others().isEmpty())
        {
            addSeparator();
            addText(Messages.IssueHover_Others);
            content.others().forEach(this::addText);
        }
    }

    private void addIssue(EditorIssue issue)
    {
        Label icon = new Label(body, SWT.NONE);
        icon.setImage(IssueImages.of(issue.severity()));
        Label source = new Label(body, SWT.NONE);
        source.setFont(JFaceResources.getFontRegistry().getBold(JFaceResources.DIALOG_FONT));
        source.setText(Messages.IssueHover_Title);
        Label details = new Label(body, SWT.NONE);
        details.setText(HoverContent.details(issue));
        GridDataFactory.fillDefaults().grab(true, false).align(SWT.FILL, SWT.CENTER).applyTo(details);
        addText(issue.message());

        Composite actions = new Composite(body, SWT.NONE);
        GridLayoutFactory.fillDefaults().spacing(16, 0).numColumns(3).applyTo(actions);
        GridDataFactory.fillDefaults().span(3, 1).applyTo(actions);
        addAction(actions, Messages.IssueHover_DescribeRule, issue, IssueActions::describeRule);
        if (issue.canSuppress())
        {
            addAction(actions, Messages.IssueHover_Suppress, issue, IssueActions::suppress);
        }
        addAction(actions, Messages.IssueHover_ShowInList, issue, IssueActions::showInList);
    }

    private void addAction(Composite parent, String label, EditorIssue issue, Consumer<EditorIssue> action)
    {
        Link link = new Link(parent, SWT.NONE);
        link.setText("<a>" + label + "</a>"); //$NON-NLS-1$ //$NON-NLS-2$
        link.addSelectionListener(SelectionListener.widgetSelectedAdapter(event ->
        {
            // The action may open a dialog or another window, so the hover goes first.
            dispose();
            action.accept(issue);
        }));
    }

    private void addText(String text)
    {
        Label label = new Label(body, SWT.WRAP);
        // A label takes an ampersand for a mnemonic.
        label.setText(text.replace("&", "&&")); //$NON-NLS-1$ //$NON-NLS-2$
        GridDataFactory.fillDefaults().span(3, 1).grab(true, false).hint(WIDTH - 40, SWT.DEFAULT).applyTo(label);
    }

    private void addSeparator()
    {
        Label separator = new Label(body, SWT.SEPARATOR | SWT.HORIZONTAL);
        GridDataFactory.fillDefaults().span(3, 1).grab(true, false).applyTo(separator);
    }

    /** New widgets do not inherit the colours of the hover window. */
    private static void applyColors(Control control, Control source)
    {
        control.setForeground(source.getForeground());
        control.setBackground(source.getBackground());
        if (control instanceof Composite composite)
        {
            for (Control child : composite.getChildren())
            {
                applyColors(child, source);
            }
        }
    }
}
