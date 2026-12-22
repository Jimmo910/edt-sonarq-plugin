/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.ImageRegistry;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.swt.graphics.Image;

import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/** The icons of the annotations. Must be used in the UI thread. */
final class IssueImages
{
    private static final String IMPORTANT = "icons/issue.png"; //$NON-NLS-1$

    private static final String OTHER = "icons/issueother.png"; //$NON-NLS-1$

    private IssueImages()
    {
    }

    /**
     * @param severity the severity, or {@code null} for SonarQube in general
     * @return the shared icon, or {@code null} when it cannot be loaded; must not be disposed
     */
    static Image of(SonarSeverity severity)
    {
        SonarqPlugin plugin = SonarqPlugin.getInstance();
        if (plugin == null)
        {
            return null;
        }
        String path = severity == null || SonarAnnotation.TYPE_IMPORTANT.equals(SonarAnnotation.typeOf(severity))
            ? IMPORTANT : OTHER;
        ImageRegistry registry = plugin.getImageRegistry();
        if (registry.getDescriptor(path) == null)
        {
            registry.put(path, ResourceLocator.imageDescriptorFromBundle(SonarqPlugin.PLUGIN_ID, path)
                .orElseGet(ImageDescriptor::getMissingImageDescriptor));
        }
        return registry.get(path);
    }
}
