/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

import ru.jimmo.edt.sonarq.core.analysis.SecretScrubber;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.issues.swt.IssuesPanel;

/** Shows a technical text that can be read, selected and copied. */
final class DetailsDialog extends Dialog
{
    private static final int COPY_ID = IDialogConstants.CLIENT_ID + 1;

    private static final int WIDTH = 560;

    private static final int HEIGHT = 240;

    private final String title;

    private final String text;

    /**
     * @param parent the parent, not {@code null}
     * @param title the title, not {@code null}
     * @param text the text, shown and copied without credentials, not {@code null}
     */
    DetailsDialog(Shell parent, String title, String text)
    {
        super(parent);
        this.title = title;
        this.text = SecretScrubber.scrub(text);
    }

    @Override
    protected boolean isResizable()
    {
        return true;
    }

    @Override
    protected void configureShell(Shell shell)
    {
        super.configureShell(shell);
        shell.setText(title);
    }

    @Override
    protected Control createDialogArea(Composite parent)
    {
        Composite area = (Composite)super.createDialogArea(parent);
        Text field = new Text(area, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP | SWT.V_SCROLL | SWT.BORDER);
        field.setText(text);
        GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
        data.widthHint = WIDTH;
        data.heightHint = HEIGHT;
        field.setLayoutData(data);
        return area;
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent)
    {
        createButton(parent, COPY_ID, Messages.Details_Copy, false);
        createButton(parent, IDialogConstants.OK_ID, IDialogConstants.CLOSE_LABEL, true);
    }

    @Override
    protected void buttonPressed(int buttonId)
    {
        if (buttonId == COPY_ID)
        {
            IssuesPanel.copy(new Clipboard(getShell().getDisplay()), text);
            return;
        }
        super.buttonPressed(buttonId);
    }
}
