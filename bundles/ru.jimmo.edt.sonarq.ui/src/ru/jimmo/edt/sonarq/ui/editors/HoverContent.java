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

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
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
 * @param others the texts of the problems of other sources at the same place that start in an earlier line, not
 *     {@code null}. The hover of EDT does not show them there
 * @param region the underlined text, not {@code null}
 */
record HoverContent(List<EditorIssue> issues, List<String> others, IRegion region)
{
    /**
     * Collects the content for a place.
     *
     * <p>There is none where the hover of EDT has a problem to show: it offers quick fixes, which would be lost. EDT
     * shows the problems that start in the line of the place.
     *
     * @param model the annotation model, not {@code null}
     * @param document the document, not {@code null}
     * @param offset the offset the mouse is at
     * @param isProblem tells whether an annotation of another source is a problem, not {@code null}
     * @return the content, or {@code null} when there is no SonarQube issue at the place or it is left to EDT
     */
    static HoverContent at(IAnnotationModel model, IDocument document, int offset, Predicate<Annotation> isProblem)
    {
        int line = lineOf(document, offset);
        boolean[] leftToEdt = new boolean[1];
        List<EditorIssue> issues = new ArrayList<>();
        // Several markers of other sources may repeat one text.
        Set<String> others = new LinkedHashSet<>();
        int[] shortest = { 0, Integer.MAX_VALUE };
        model.getAnnotationIterator().forEachRemaining(annotation ->
        {
            Position position = annotation.isMarkedDeleted() ? null : model.getPosition(annotation);
            if (position == null || !covers(position, offset))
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
                leftToEdt[0] |= lineOf(document, position.getOffset()) == line;
            }
        });
        if (issues.isEmpty() || leftToEdt[0])
        {
            return null;
        }
        issues.sort((left, right) -> left.severity().compareTo(right.severity()));
        return new HoverContent(List.copyOf(issues), List.copyOf(others), new Region(shortest[0], shortest[1]));
    }

    /** Tells whether the character at the offset is underlined; an empty position only has its own offset. */
    private static boolean covers(Position position, int offset)
    {
        return position.includes(offset) || position.getLength() == 0 && position.getOffset() == offset;
    }

    private static int lineOf(IDocument document, int offset)
    {
        try
        {
            return document.getLineOfOffset(offset);
        }
        catch (BadLocationException e)
        {
            return -1;
        }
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
        if (issue.origin() == IssueOrigin.LIVE)
        {
            return NLS.bind(Messages.IssueHover_Details, severity, Messages.IssueHover_OriginLive);
        }
        return NLS.bind(Messages.IssueHover_Details, severity,
            issue.file() != null && EditorIssue.isWithoutServer(issue.file()) ? Messages.IssueHover_OriginCheck
                : Messages.IssueHover_OriginServer);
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
