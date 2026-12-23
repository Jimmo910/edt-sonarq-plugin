/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Tests for {@link IssueSelection}. An issue is a letter for its severity and a number. */
public class IssueSelectionTest
{
    private static final String SEVERITIES = "BCMNI";

    private static IssueSelection select(int limit, String... names)
    {
        IssueSelection selection = new IssueSelection(limit);
        for (String name : names)
        {
            SonarSeverity severity = SonarSeverity.values()[SEVERITIES.indexOf(name.charAt(0))];
            if (selection.accepts(severity))
            {
                selection.add(
                    new SonarIssue(name, "Rule", severity, SonarIssueType.CODE_SMELL, "p:src/A.bsl", "text", 1));
            }
        }
        return selection;
    }

    private static String kept(int limit, String... names)
    {
        return String.join(" ", select(limit, names).issues().stream().map(SonarIssue::key).toList());
    }

    @Test
    public void theMostSevereStayInTheOrderOfTheReport()
    {
        assertEquals("M1 C1 B1 M2", kept(4, "N1", "M1", "N2", "C1", "I1", "B1", "M2", "M3", "N3"));
        assertEquals("B1 B2", kept(2, "C1", "C2", "B1", "M1", "B2", "B3"));
    }

    @Test
    public void ofTheLastSeverityTheFirstOnesStay()
    {
        assertEquals("M1 M2 C1", kept(3, "M1", "M2", "M3", "C1", "M4"));
        assertEquals("minor and info issues are equal, as in the view", "I1 N1", kept(2, "I1", "N1", "I2", "N2"));
    }

    @Test
    public void nothingIsLeftOutAtTheLimit()
    {
        IssueSelection full = select(3, "N1", "I1", "B1");
        assertEquals(3, full.issues().size());
        assertEquals(Map.of(), full.leftOut());
        assertEquals("", kept(0, "B1"));
    }

    @Test
    public void whatIsLeftOutIsCounted()
    {
        IssueSelection selection = select(2, "N1", "I1", "M1", "I2", "C1", "C2", "M2");
        assertEquals(List.of("C1", "C2"), selection.issues().stream().map(SonarIssue::key).toList());
        assertEquals(Map.of(SonarSeverity.MAJOR, 2, SonarSeverity.MINOR, 1, SonarSeverity.INFO, 2),
            selection.leftOut());
    }

    /** Compares with sorting everything, for every limit. */
    @Test
    public void theChoiceIsTheOneOfAStableSort()
    {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 60; i++)
        {
            names.add("" + SEVERITIES.charAt(i * i * 7 % 11 % 5) + i);
        }
        for (int limit = 0; limit <= names.size(); limit++)
        {
            List<String> sorted = new ArrayList<>(names);
            sorted.sort((one, other) -> Integer.compare(rank(one), rank(other)));
            List<String> expected = new ArrayList<>(names);
            expected.retainAll(sorted.subList(0, limit));
            assertEquals(String.join(" ", expected), kept(limit, names.toArray(String[]::new)));
        }
    }

    private static int rank(String name)
    {
        return Math.min(SEVERITIES.indexOf(name.charAt(0)), 3);
    }
}
