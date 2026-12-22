/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.IssueSearchPage;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.model.ProfileInfo;
import ru.jimmo.edt.sonarq.core.model.RulesPage;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/**
 * Parses the answers {@link SonarDataClient} asks for. An answer without the list it must have is malformed and
 * raises an unchecked exception; it never becomes an empty list.
 */
final class ServerDataParser
{
    /** Values of "status" (old servers) and "issueStatus" (since 10.4) of issues nobody has to fix. */
    private static final Set<String> CLOSED = Set.of(
        "RESOLVED", "CLOSED", //$NON-NLS-1$ //$NON-NLS-2$
        "ACCEPTED", "FALSE_POSITIVE", "FIXED"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

    private static final String KEY = "key"; //$NON-NLS-1$

    private static final String NAME = "name"; //$NON-NLS-1$

    private static final String TOTAL = "total"; //$NON-NLS-1$

    private ServerDataParser()
    {
    }

    static IssueSearchPage parseIssues(String json)
    {
        JsonObject root = root(json);
        List<SonarIssue> open = new ArrayList<>();
        List<String> closed = new ArrayList<>();
        for (JsonElement element : list(root, "issues")) //$NON-NLS-1$
        {
            JsonObject issue = element.getAsJsonObject();
            if (isClosed(issue))
            {
                closed.add(string(issue, KEY));
            }
            else
            {
                open.add(SonarJsonParser.parseIssue(issue));
            }
        }
        return new IssueSearchPage(open, closed, total(root), facet(root));
    }

    static IssueSearchPage parseHotspots(String json)
    {
        JsonObject root = root(json);
        List<SonarIssue> open = new ArrayList<>();
        List<String> closed = new ArrayList<>();
        for (JsonElement element : list(root, "hotspots")) //$NON-NLS-1$
        {
            JsonObject hotspot = element.getAsJsonObject();
            String status = string(hotspot, "status"); //$NON-NLS-1$
            if (!status.isEmpty() && !"TO_REVIEW".equals(status)) //$NON-NLS-1$
            {
                closed.add(string(hotspot, KEY));
                continue;
            }
            open.add(new SonarIssue(string(hotspot, KEY), string(hotspot, "ruleKey"), //$NON-NLS-1$
                severityOf(string(hotspot, "vulnerabilityProbability")), //$NON-NLS-1$
                SonarIssueType.SECURITY_HOTSPOT, string(hotspot, "component"), //$NON-NLS-1$
                string(hotspot, "message"), SonarJsonParser.asInt(hotspot, "line", 0)) //$NON-NLS-1$ //$NON-NLS-2$
                    .withLocation(SonarJsonParser.parseRange(hotspot), SonarIssue.NO_HASH));
        }
        return new IssueSearchPage(open, closed, total(root), Map.of());
    }

    static List<MergeRequestInfo> parseMergeRequests(String json)
    {
        List<MergeRequestInfo> result = new ArrayList<>();
        for (JsonElement element : list(root(json), "pullRequests")) //$NON-NLS-1$
        {
            JsonObject request = element.getAsJsonObject();
            result.add(new MergeRequestInfo(string(request, KEY), string(request, "title"), //$NON-NLS-1$
                string(request, "branch"), string(request, "base"), //$NON-NLS-1$ //$NON-NLS-2$
                string(request, "target"), //$NON-NLS-1$
                string(request, "analysisDate"), string(request, "url"))); //$NON-NLS-1$ //$NON-NLS-2$
        }
        return result;
    }

    static AnalysisStamp parseLastAnalysis(String json)
    {
        JsonArray analyses = list(root(json), "analyses"); //$NON-NLS-1$
        if (analyses.isEmpty())
        {
            return AnalysisStamp.UNKNOWN;
        }
        JsonObject last = analyses.get(0).getAsJsonObject();
        String revision = string(last, "revision"); //$NON-NLS-1$
        return new AnalysisStamp(string(last, KEY), string(last, "date"), //$NON-NLS-1$
            revision.isEmpty() ? null : revision);
    }

    static String parseComponentKey(String json)
    {
        return root(json).getAsJsonObject("component").get(KEY).getAsString(); //$NON-NLS-1$
    }

    static Optional<ProfileInfo> parseProfile(String json)
    {
        JsonArray profiles = list(root(json), "profiles"); //$NON-NLS-1$
        if (profiles.isEmpty())
        {
            return Optional.empty();
        }
        JsonObject profile = profiles.get(0).getAsJsonObject();
        return Optional.of(new ProfileInfo(profile.get(KEY).getAsString(), string(profile, NAME),
            string(profile, "rulesUpdatedAt"))); //$NON-NLS-1$
    }

    static RulesPage parseRulesPage(String json)
    {
        JsonObject root = root(json);
        return new RulesPage(json, list(root, "rules").size(), total(root)); //$NON-NLS-1$
    }

    /**
     * @param probability the "vulnerabilityProbability" of a hotspot, not {@code null}
     * @return the severity to show it with, never {@code null}
     */
    static SonarSeverity severityOf(String probability)
    {
        return switch (probability)
        {
            case "HIGH" -> SonarSeverity.CRITICAL; //$NON-NLS-1$
            case "MEDIUM" -> SonarSeverity.MAJOR; //$NON-NLS-1$
            default -> SonarSeverity.MINOR;
        };
    }

    private static boolean isClosed(JsonObject issue)
    {
        return !string(issue, "resolution").isEmpty() //$NON-NLS-1$
            || CLOSED.contains(string(issue, "status")) //$NON-NLS-1$
            || CLOSED.contains(string(issue, "issueStatus")); //$NON-NLS-1$
    }

    private static Map<String, Integer> facet(JsonObject root)
    {
        Map<String, Integer> counts = new TreeMap<>();
        JsonArray facets = root.getAsJsonArray("facets"); //$NON-NLS-1$
        if (facets == null || facets.isEmpty())
        {
            return counts;
        }
        for (JsonElement element : list(facets.get(0).getAsJsonObject(), "values")) //$NON-NLS-1$
        {
            JsonObject value = element.getAsJsonObject();
            int count = SonarJsonParser.asInt(value, "count", 0); //$NON-NLS-1$
            if (count > 0)
            {
                counts.put(string(value, "val"), Integer.valueOf(count)); //$NON-NLS-1$
            }
        }
        return counts;
    }

    /** Old servers write the total only at the top level, new ones only in "paging". */
    private static int total(JsonObject root)
    {
        JsonObject paging = root.getAsJsonObject("paging"); //$NON-NLS-1$
        return (paging != null && paging.has(TOTAL) ? paging : root).get(TOTAL).getAsInt();
    }

    private static JsonObject root(String json)
    {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static JsonArray list(JsonObject object, String member)
    {
        return object.get(member).getAsJsonArray();
    }

    private static String string(JsonObject object, String member)
    {
        return SonarJsonParser.asString(object, member);
    }
}
