/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.function.Predicate;

import org.eclipse.jface.text.IInformationControlCreator;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.ITextHover;
import org.eclipse.jface.text.ITextHoverExtension;
import org.eclipse.jface.text.ITextHoverExtension2;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.Region;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.ISourceViewer;
import org.eclipse.ui.texteditor.DefaultMarkerAnnotationAccess;

/**
 * The hover over SonarQube issues in the module editor.
 *
 * <p>EDT asks the hovers registered at {@code com._1c.g5.v8.dt.lcore.ui.hovers} in the order of their priority and
 * shows the first one that has something for the place. This one is the first and gives way to the hover of EDT where
 * EDT has a problem itself. It also gives way when it fails. One object serves all editors.
 */
public final class SonarTextHover implements ITextHover, ITextHoverExtension, ITextHoverExtension2
{
    private static final String[] PROBLEM_TYPES = { "org.eclipse.ui.workbench.texteditor.error", //$NON-NLS-1$
        "org.eclipse.ui.workbench.texteditor.warning", //$NON-NLS-1$
        "org.eclipse.ui.workbench.texteditor.info" }; //$NON-NLS-1$

    private final Predicate<Annotation> isProblem;

    /** Creates the hover for the extension point. */
    public SonarTextHover()
    {
        this(new ProblemTypes());
    }

    /**
     * @param isProblem tells whether an annotation of another source is a problem, not {@code null}
     */
    SonarTextHover(Predicate<Annotation> isProblem)
    {
        this.isProblem = isProblem;
    }

    @Override
    public IRegion getHoverRegion(ITextViewer viewer, int offset)
    {
        HoverContent content = contentAt(viewer, offset);
        return content != null ? new HoverRegion(content.region(), offset) : null;
    }

    @Override
    public Object getHoverInfo2(ITextViewer viewer, IRegion region)
    {
        return contentAt(viewer, offsetOf(region));
    }

    @Override
    @Deprecated
    public String getHoverInfo(ITextViewer viewer, IRegion region)
    {
        HoverContent content = contentAt(viewer, offsetOf(region));
        return content != null ? content.issues().get(0).message() : null;
    }

    @Override
    public IInformationControlCreator getHoverControlCreator()
    {
        return SonarHoverControl::new;
    }

    private static int offsetOf(IRegion region)
    {
        return region instanceof HoverRegion own ? own.hovered : region.getOffset();
    }

    private HoverContent contentAt(ITextViewer viewer, int offset)
    {
        try
        {
            return viewer instanceof ISourceViewer sourceViewer && sourceViewer.getAnnotationModel() != null
                ? HoverContent.at(sourceViewer.getAnnotationModel(), viewer.getDocument(), offset, isProblem) : null;
        }
        catch (RuntimeException | LinkageError e)
        {
            FailureLog.log(SonarTextHover.class, e);
            return null;
        }
    }

    /** The underlined text together with the place of the mouse, where other issues may overlap. */
    private static final class HoverRegion extends Region
    {
        private final int hovered;

        HoverRegion(IRegion underlined, int hovered)
        {
            super(underlined.getOffset(), underlined.getLength());
            this.hovered = hovered;
        }
    }

    /** Accepts errors, warnings and infos, the problems the hover of EDT shows. */
    private static final class ProblemTypes implements Predicate<Annotation>
    {
        private final DefaultMarkerAnnotationAccess access = new DefaultMarkerAnnotationAccess();

        @Override
        public boolean test(Annotation annotation)
        {
            for (String type : PROBLEM_TYPES)
            {
                if (access.isSubtype(annotation.getType(), type))
                {
                    return true;
                }
            }
            return false;
        }
    }
}
