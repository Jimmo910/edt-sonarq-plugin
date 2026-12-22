/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import org.eclipse.jface.text.IInformationControlCreator;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.ITextHover;
import org.eclipse.jface.text.ITextHoverExtension;
import org.eclipse.jface.text.ITextHoverExtension2;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.ISourceViewer;
import org.eclipse.ui.texteditor.DefaultMarkerAnnotationAccess;

/**
 * The hover over SonarQube issues in the module editor.
 *
 * <p>EDT asks the hovers registered at {@code com._1c.g5.v8.dt.lcore.ui.hovers} in the order of their priority and
 * shows the first one that has something for the place. One object serves all editors.
 */
public final class SonarTextHover implements ITextHover, ITextHoverExtension, ITextHoverExtension2
{
    private static final String[] PROBLEM_TYPES = { "org.eclipse.ui.workbench.texteditor.error", //$NON-NLS-1$
        "org.eclipse.ui.workbench.texteditor.warning", //$NON-NLS-1$
        "org.eclipse.ui.workbench.texteditor.info" }; //$NON-NLS-1$

    private final DefaultMarkerAnnotationAccess annotationAccess = new DefaultMarkerAnnotationAccess();

    @Override
    public IRegion getHoverRegion(ITextViewer viewer, int offset)
    {
        HoverContent content = contentAt(viewer, offset);
        return content != null ? content.region() : null;
    }

    @Override
    public Object getHoverInfo2(ITextViewer viewer, IRegion region)
    {
        return contentAt(viewer, region.getOffset());
    }

    @Override
    @Deprecated
    public String getHoverInfo(ITextViewer viewer, IRegion region)
    {
        HoverContent content = contentAt(viewer, region.getOffset());
        return content != null ? content.issues().get(0).message() : null;
    }

    @Override
    public IInformationControlCreator getHoverControlCreator()
    {
        return SonarHoverControl::new;
    }

    private HoverContent contentAt(ITextViewer viewer, int offset)
    {
        return viewer instanceof ISourceViewer sourceViewer && sourceViewer.getAnnotationModel() != null
            ? HoverContent.at(sourceViewer.getAnnotationModel(), offset, this::isProblem) : null;
    }

    private boolean isProblem(Annotation annotation)
    {
        for (String type : PROBLEM_TYPES)
        {
            if (annotationAccess.isSubtype(annotation.getType(), type))
            {
                return true;
            }
        }
        return false;
    }
}
