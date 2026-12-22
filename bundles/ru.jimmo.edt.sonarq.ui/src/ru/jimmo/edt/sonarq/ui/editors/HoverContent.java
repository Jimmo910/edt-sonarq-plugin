/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.Region;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IAnnotationModel;
import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.Messages;

/**
 * What the hover over a SonarQube issue shows.
 *
 * @param issues the issues at the place, the most severe first, not {@code null}
 * @param others the texts of the problems other sources report at the same place, not {@code null}. The editor shows
 *     one hover only, so they would be hidden otherwise
 * @param region the underlined text, not {@code null}
 */
record HoverContent(List<EditorIssue> issues, List<String> others, IRegion region)
{
    /**
     * Collects the content for a place.
     *
     * @param model the annotation model, not {@code null}
     * @param offset the offset the mouse is at
     * @param isProblem tells whether an annotation of another source is a problem, not {@code null}
     * @return the content, or {@code null} when there is no SonarQube issue at the place
     */
    static HoverContent at(IAnnotationModel model, int offset, Predicate<Annotation> isProblem)
    {
        List<EditorIssue> issues = new ArrayList<>();
        // Several markers of other sources may repeat one text.
        Set<String> others = new LinkedHashSet<>();
        int[] shortest = { 0, Integer.MAX_VALUE };
        model.getAnnotationIterator().forEachRemaining(annotation ->
        {
            Position position = annotation.isMarkedDeleted() ? null : model.getPosition(annotation);
            if (position == null || offset < position.getOffset()
                || offset > position.getOffset() + position.getLength())
            {
                return;
            }
            EditorIssue issue = EditorIssue.of(annotation);
            if (issue != null)
            {
                issues.add(issue);
                if (position.getLength() < shortest[1])
                {
                    shortest[0] = position.getOffset();
                    shortest[1] = position.getLength();
                }
            }
            else if (annotation.getText() != null && isProblem.test(annotation))
            {
                others.add(annotation.getText());
            }
        });
        if (issues.isEmpty())
        {
            return null;
        }
        issues.sort((left, right) -> left.severity().compareTo(right.severity()));
        return new HoverContent(List.copyOf(issues), List.copyOf(others), new Region(shortest[0], shortest[1]));
    }

    /**
     * @param issue the issue, not {@code null}
     * @return its severity and, if known, where it comes from, never {@code null}
     */
    static String details(EditorIssue issue)
    {
        String severity = severityName(issue.severity());
        if (issue.origin() == null)
        {
            return severity;
        }
        return NLS.bind(Messages.IssueHover_Details, severity, issue.origin() == IssueOrigin.LIVE
            ? Messages.IssueHover_OriginLive : Messages.IssueHover_OriginServer);
    }

    private static String severityName(SonarSeverity severity)
    {
        return switch (severity)
        {
            case BLOCKER -> Messages.IssueHover_Blocker;
            case CRITICAL -> Messages.IssueHover_Critical;
            case MAJOR -> Messages.IssueHover_Major;
            case MINOR -> Messages.IssueHover_Minor;
            case INFO -> Messages.IssueHover_Info;
        };
    }
}
