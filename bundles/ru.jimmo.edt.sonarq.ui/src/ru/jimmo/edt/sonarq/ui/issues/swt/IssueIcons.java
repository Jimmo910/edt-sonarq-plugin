/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.net.URL;

import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.LocalResourceManager;
import org.eclipse.jface.resource.ResourceManager;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Control;

import ru.jimmo.edt.sonarq.ui.issues.OriginKind;
import ru.jimmo.edt.sonarq.ui.issues.SeverityGroup;

/** The icons of the view for light and dark themes, drawn by {@code scripts/icons.py}. */
final class IssueIcons
{
    static final String REFRESH = "refresh"; //$NON-NLS-1$

    static final String CANCEL = "cancel"; //$NON-NLS-1$

    static final String SETTINGS = "settings"; //$NON-NLS-1$

    static final String GROUP = "group"; //$NON-NLS-1$

    static final String DETAILS = "details"; //$NON-NLS-1$

    private final ResourceManager resources;

    /**
     * @param owner the control whose disposal frees the images, not {@code null}
     */
    IssueIcons(Control owner)
    {
        resources = new LocalResourceManager(JFaceResources.getResources(owner.getDisplay()), owner);
    }

    /**
     * @param name one of the constants, not {@code null}
     * @param dark whether the icon is drawn on a dark background
     * @return the image, never {@code null}
     */
    Image get(String name, boolean dark)
    {
        return resources.create(descriptor(name, dark));
    }

    /**
     * @param severity the severity, not {@code null}
     * @return the name of its icon, never {@code null}
     */
    static String name(SeverityGroup severity)
    {
        return switch (severity)
        {
            case BLOCKING -> "blocking"; //$NON-NLS-1$
            case CRITICAL -> "critical"; //$NON-NLS-1$
            case MAJOR -> "major"; //$NON-NLS-1$
            case OTHER -> "other"; //$NON-NLS-1$
        };
    }

    Image get(SeverityGroup severity, boolean dark)
    {
        return get(name(severity), dark);
    }

    /**
     * @param origin where an issue comes from, not {@code null}
     * @return the name of its icon, never {@code null}
     */
    static String name(OriginKind origin)
    {
        return switch (origin)
        {
            case SERVER -> "server"; //$NON-NLS-1$
            case CHECK -> "check"; //$NON-NLS-1$
            case LIVE -> "live"; //$NON-NLS-1$
            case UNVERIFIED -> "unverified"; //$NON-NLS-1$
            case STALE -> "stale"; //$NON-NLS-1$
        };
    }

    Image get(OriginKind origin, boolean dark)
    {
        return get(name(origin), dark);
    }

    private static ImageDescriptor descriptor(String name, boolean dark)
    {
        String theme = dark ? "dark/" : "light/"; //$NON-NLS-1$ //$NON-NLS-2$
        URL url = IssueIcons.class.getResource("/icons/issues/" + theme + name + ".png"); //$NON-NLS-1$ //$NON-NLS-2$
        return url != null ? ImageDescriptor.createFromURL(url) : ImageDescriptor.getMissingImageDescriptor();
    }
}
