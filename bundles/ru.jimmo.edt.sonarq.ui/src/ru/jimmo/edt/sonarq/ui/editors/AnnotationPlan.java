/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.ArrayList;
import java.util.List;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;
import ru.jimmo.edt.sonarq.ui.markers.TextOffsets;

/**
 * What an open editor has to show for the issues of its file.
 *
 * @param source where the annotations come from, not {@code null}
 * @param issues the places of the issues, empty unless they are shown directly, not {@code null}
 */
record AnnotationPlan(Source source, List<Place> issues)
{
    /** Where the annotations of an editor come from. */
    enum Source
    {
        /** The issues belong to another text: what is shown now stays and moves along with the edits. */
        UNCHANGED,
        /** The markers of the file are up to date and show everything. */
        MARKERS,
        /** The issues are shown directly, the markers of the file are not shown. */
        ISSUES
    }

    /**
     * @return the plan of an editor that shows neither markers nor issues, never {@code null}
     */
    static AnnotationPlan nothing()
    {
        return new AnnotationPlan(Source.ISSUES, List.of());
    }

    /**
     * Decides what to show. Reads and compares whole texts, so it must not run in the UI thread.
     *
     * @param text the text of the editor, not {@code null}
     * @param dirty whether it has unsaved changes
     * @param issues the issues of the file, or {@code null} when it has none
     * @param markersWritten whether the markers of the file show these issues
     * @return the plan, never {@code null}
     */
    static AnnotationPlan of(String text, boolean dirty, FileIssues issues, boolean markersWritten)
    {
        if (!dirty && markersWritten)
        {
            return new AnnotationPlan(Source.MARKERS, List.of());
        }
        // Issues without a text belong to the saved one.
        boolean sameText = issues == null || issues.text() == null ? !dirty
            : SourceText.of(text).sameLines(issues.text());
        if (!sameText)
        {
            return new AnnotationPlan(Source.UNCHANGED, List.of());
        }
        List<Place> places = new ArrayList<>();
        if (issues != null)
        {
            TextOffsets offsets = TextOffsets.of(text);
            for (MergedIssue merged : issues.issues())
            {
                if (IssueMarkers.hasLine(merged.place()))
                {
                    offsets.locate(merged.issue().line(), merged.issue().range())
                        .ifPresent(range -> places.add(new Place(merged, range.start(), range.length())));
                }
            }
        }
        return new AnnotationPlan(Source.ISSUES, List.copyOf(places));
    }

    /**
     * An issue and the characters to underline.
     *
     * @param issue the issue
     * @param offset the offset of the first character
     * @param length the number of characters
     */
    record Place(MergedIssue issue, int offset, int length)
    {
    }
}
