/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IAnnotationModel;

import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.SessionManager;

/**
 * An issue as the user meets it: in an editor or in the Problems view, with or without a marker.
 *
 * @param file the file, may be {@code null} when it is not known
 * @param key the key of the issue, not {@code null}
 * @param ruleKey the rule key, not {@code null}
 * @param severity the severity, not {@code null}
 * @param message the message, not {@code null}
 * @param origin who reported the issue, or {@code null} when it is not known
 * @param marker the marker, or {@code null} when the issue is shown without one
 * @param merged the issue, or {@code null} when only the marker is known
 */
public record EditorIssue(IFile file, String key, String ruleKey, SonarSeverity severity, String message,
    IssueOrigin origin, IMarker marker, MergedIssue merged)
{
    /**
     * @param marker a marker, not {@code null}
     * @return its issue, or {@code null} when it is not one of SonarQube or was deleted
     */
    public static EditorIssue of(IMarker marker)
    {
        String ruleKey = marker.getAttribute(IssueMarkers.ATTR_RULE_KEY, ""); //$NON-NLS-1$
        if (ruleKey.isEmpty())
        {
            return null;
        }
        String origin = marker.getAttribute(IssueMarkers.ATTR_ORIGIN, null);
        return new EditorIssue(marker.getResource() instanceof IFile file ? file : null,
            marker.getAttribute(IssueMarkers.ATTR_ISSUE_KEY, ""), ruleKey, //$NON-NLS-1$
            SonarSeverity.fromJson(marker.getAttribute(IssueMarkers.ATTR_SONAR_SEVERITY, null)),
            marker.getAttribute(IssueMarkers.ATTR_ISSUE_MESSAGE, ""), //$NON-NLS-1$
            origin != null ? IssueOrigin.valueOf(origin) : null, marker, null);
    }

    /**
     * @param file the file, not {@code null}
     * @param merged the issue, not {@code null}
     * @return the issue, never {@code null}
     */
    public static EditorIssue of(IFile file, MergedIssue merged)
    {
        return new EditorIssue(file, merged.id().value(), merged.issue().ruleKey(), merged.issue().severity(),
            merged.issue().message(), merged.origin(), null, merged);
    }

    /**
     * @param annotation an annotation of any kind, not {@code null}
     * @return its issue, or {@code null} when it does not stand for one of SonarQube
     */
    static EditorIssue of(Annotation annotation)
    {
        if (annotation instanceof SonarAnnotation own)
        {
            return of(own.file(), own.issue());
        }
        IMarker marker = TextEditorDocument.markerOf(annotation);
        return marker != null ? of(marker) : null;
    }

    /**
     * Collects the issues for the quick fixes at a caret position. The caret stands between two characters, so both
     * ends of an underlined text belong to it.
     *
     * @param model the annotation model, not {@code null}
     * @param document the document, not {@code null}
     * @param offset the position of the caret
     * @return the issues underlined at the position, or if there are none, those that start in its line
     */
    static List<EditorIssue> near(IAnnotationModel model, IDocument document, int offset)
    {
        List<EditorIssue> exact = new ArrayList<>();
        List<EditorIssue> inLine = new ArrayList<>();
        IRegion line;
        try
        {
            line = document.getLineInformationOfOffset(offset);
        }
        catch (BadLocationException e)
        {
            return List.of();
        }
        model.getAnnotationIterator().forEachRemaining(annotation ->
        {
            Position position = annotation.isMarkedDeleted() ? null : model.getPosition(annotation);
            EditorIssue issue = position != null ? of(annotation) : null;
            if (issue == null)
            {
                return;
            }
            int start = position.getOffset();
            if (start <= offset && offset <= start + position.getLength())
            {
                exact.add(issue);
            }
            else if (line.getOffset() <= start && start <= line.getOffset() + line.getLength())
            {
                inLine.add(issue);
            }
        });
        return exact.isEmpty() ? inLine : exact;
    }

    /**
     * @param file a file, not {@code null}
     * @return whether its project is used without a server, so that nothing comes from one
     */
    static boolean isWithoutServer(IFile file)
    {
        return SessionManager.getInstance().flatMap(manager -> manager.find(file.getProject()))
            .map(session -> session.state().binding().kind() == BindingState.Kind.WITHOUT_SERVER).orElse(false);
    }

    /**
     * @return whether the line of the issue is known, so that a suppression can be offered
     */
    public boolean canSuppress()
    {
        return merged != null ? merged.place() == IssuePlace.LINE
            : marker != null && marker.getAttribute(IMarker.LINE_NUMBER, -1) > 0;
    }
}
