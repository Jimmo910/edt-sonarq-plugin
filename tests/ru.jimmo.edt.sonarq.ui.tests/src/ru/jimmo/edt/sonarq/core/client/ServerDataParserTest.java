/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.IssueSearchPage;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;

/** Tests for {@link ServerDataParser}. */
public class ServerDataParserTest
{
    private static String issue(String key, String fields)
    {
        return "{\"key\":\"" + key + "\",\"rule\":\"bsl:Typo\",\"severity\":\"MAJOR\",\"type\":\"CODE_SMELL\","
            + "\"component\":\"trade:src/M.bsl\",\"message\":\"m\"" + fields + "}";
    }

    private static IssueSearchPage issues(String... issues)
    {
        return ServerDataParser.parseIssues(
            "{\"paging\":{\"total\":" + issues.length + "},\"issues\":[" + String.join(",", issues) + "]}");
    }

    private static List<String> openKeys(IssueSearchPage page)
    {
        return page.issues().stream().map(SonarIssue::key).toList();
    }

    @Test
    public void readsRangeAndHash()
    {
        SonarIssue issue = issues(issue("I1", ",\"line\":3,\"hash\":\"0cc1\",\"pullRequest\":\"17\",\"textRange\":"
            + "{\"startLine\":3,\"endLine\":4,\"startOffset\":2,\"endOffset\":9}")).issues().get(0);
        assertEquals(3, issue.line());
        assertEquals("0cc1", issue.lineHash());
        assertEquals(new TextRange(3, 2, 4, 9), issue.range());
    }

    @Test
    public void anIssueOfAFileHasNoRange()
    {
        SonarIssue issue = issues(issue("I1", "")).issues().get(0);
        assertEquals(0, issue.line());
        assertNull(issue.range());
        assertEquals(SonarIssue.NO_HASH, issue.lineHash());
    }

    @Test
    public void openIssuesOfOldAndNewServersAreKept()
    {
        IssueSearchPage page = issues(
            issue("old", ",\"status\":\"REOPENED\""),
            issue("both", ",\"status\":\"CONFIRMED\",\"issueStatus\":\"CONFIRMED\""),
            issue("new", ",\"issueStatus\":\"OPEN\""),
            issue("none", ""));
        assertEquals(List.of("old", "both", "new", "none"), openKeys(page));
        assertEquals(List.of(), page.closedKeys());
    }

    @Test
    public void acceptedAndFalsePositiveIssuesAreClosed()
    {
        IssueSearchPage page = issues(
            issue("open", ",\"issueStatus\":\"OPEN\""),
            issue("wontfix", ",\"status\":\"RESOLVED\",\"resolution\":\"WONTFIX\""),
            issue("accepted", ",\"status\":\"RESOLVED\",\"issueStatus\":\"ACCEPTED\""),
            issue("newAccepted", ",\"issueStatus\":\"ACCEPTED\""),
            issue("falsePositive", ",\"issueStatus\":\"FALSE_POSITIVE\""),
            issue("fixed", ",\"status\":\"CLOSED\",\"issueStatus\":\"FIXED\""));
        assertEquals(List.of("open"), openKeys(page));
        assertEquals(5, page.closedKeys().size());
        assertEquals(6, page.received());
    }

    @Test
    public void readsTheFacetWithoutEmptyValues()
    {
        IssueSearchPage page = ServerDataParser.parseIssues("""
            {"total":5,"issues":[],"facets":[{"property":"severities","values":[
              {"val":"MINOR","count":2},{"val":"MAJOR","count":3},{"val":"INFO","count":0}]}]}""");
        assertEquals(5, page.total());
        assertEquals(Map.of("MAJOR", 3, "MINOR", 2), page.facet());
    }

    @Test
    public void anAnswerWithoutTheListIsMalformed()
    {
        assertThrows(RuntimeException.class, () -> ServerDataParser.parseIssues("{\"paging\":{\"total\":1}}"));
        assertThrows(RuntimeException.class, () -> ServerDataParser.parseMergeRequests("{}"));
        assertThrows(RuntimeException.class, () -> ServerDataParser.parseLastAnalysis("{}"));
    }

    @Test
    public void hotspotsBecomeIssues()
    {
        IssueSearchPage page = ServerDataParser.parseHotspots("""
            {"paging":{"pageIndex":1,"pageSize":500,"total":2},"hotspots":[
              {"key":"H1","component":"trade:src/M.bsl","project":"trade","securityCategory":"others",
               "vulnerabilityProbability":"HIGH","status":"TO_REVIEW","line":7,"message":"Check this",
               "ruleKey":"bsl:UsingHardcodePath",
               "textRange":{"startLine":7,"endLine":7,"startOffset":1,"endOffset":5}},
              {"key":"H2","status":"REVIEWED"}]}""");
        SonarIssue hotspot = page.issues().get(0);
        assertEquals(SonarIssueType.SECURITY_HOTSPOT, hotspot.type());
        assertEquals(SonarSeverity.CRITICAL, hotspot.severity());
        assertEquals("bsl:UsingHardcodePath", hotspot.ruleKey());
        assertEquals(new TextRange(7, 1, 7, 5), hotspot.range());
        assertEquals(List.of("H2"), page.closedKeys());
    }

    @Test
    public void theProbabilityGivesTheSeverity()
    {
        assertEquals(SonarSeverity.CRITICAL, ServerDataParser.severityOf("HIGH"));
        assertEquals(SonarSeverity.MAJOR, ServerDataParser.severityOf("MEDIUM"));
        assertEquals(SonarSeverity.MINOR, ServerDataParser.severityOf("LOW"));
    }
}
