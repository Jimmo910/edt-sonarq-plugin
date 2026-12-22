/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.handlers.HandlerUtil;

/** Opens the issues view. */
public final class ShowIssuesHandler extends AbstractHandler
{
    @Override
    public Object execute(ExecutionEvent event) throws ExecutionException
    {
        try
        {
            HandlerUtil.getActiveWorkbenchWindowChecked(event).getActivePage().showView(IssuesView.VIEW_ID);
            return null;
        }
        catch (PartInitException e)
        {
            throw new ExecutionException(e.getMessage(), e);
        }
    }
}
