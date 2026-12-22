/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import org.eclipse.jface.resource.FontDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.LocalResourceManager;
import org.eclipse.jface.resource.ResourceManager;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.widgets.Control;

/** Fonts derived from the font of a control. */
final class Fonts
{
    private static final String RESOURCES = "ru.jimmo.edt.sonarq.fonts"; //$NON-NLS-1$

    private Fonts()
    {
    }

    static Font bold(Control control)
    {
        return create(control, 0);
    }

    /** The font of the title of a page. */
    static Font title(Control control)
    {
        return create(control, 2);
    }

    /** The font of source code. */
    static Font code()
    {
        return JFaceResources.getTextFont();
    }

    private static Font create(Control control, int larger)
    {
        ResourceManager resources = (ResourceManager)control.getData(RESOURCES);
        if (resources == null)
        {
            resources = new LocalResourceManager(JFaceResources.getResources(control.getDisplay()), control);
            control.setData(RESOURCES, resources);
        }
        return resources
            .create(FontDescriptor.createFrom(control.getFont()).setStyle(SWT.BOLD).increaseHeight(larger));
    }
}
