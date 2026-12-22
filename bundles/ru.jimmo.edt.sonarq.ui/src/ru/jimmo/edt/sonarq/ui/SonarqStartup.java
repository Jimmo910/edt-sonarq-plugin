/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui;

import org.eclipse.ui.IStartup;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.PlatformUI;

import ru.jimmo.edt.sonarq.ui.editors.WorkbenchEditors;
import ru.jimmo.edt.sonarq.ui.session.SessionManager;

/** Starts to follow the editors and the projects together with the workbench, and stops with the plug-in. */
public final class SonarqStartup implements IStartup
{
    @Override
    public void earlyStartup()
    {
        if (PlatformUI.isWorkbenchRunning())
        {
            PlatformUI.getWorkbench().getDisplay().asyncExec(SonarqStartup::ensureStarted);
        }
    }

    /**
     * Starts everything that is not started yet. The issues view calls this too, because the user can switch the early
     * start of a plug-in off. Must be called in the UI thread.
     */
    public static void ensureStarted()
    {
        if (SonarqPlugin.getInstance() != null && PlatformUI.isWorkbenchRunning())
        {
            IWorkbench workbench = PlatformUI.getWorkbench();
            WorkbenchEditors.start(workbench);
            SessionManager.start(workbench);
        }
    }

    /** Stops everything, so that a dynamic update leaves nothing behind that belongs to the old class loader. */
    public static void shutdown()
    {
        SessionManager.stop();
        if (PlatformUI.isWorkbenchRunning() && !PlatformUI.getWorkbench().getDisplay().isDisposed())
        {
            PlatformUI.getWorkbench().getDisplay().asyncExec(WorkbenchEditors::stop);
        }
    }
}
