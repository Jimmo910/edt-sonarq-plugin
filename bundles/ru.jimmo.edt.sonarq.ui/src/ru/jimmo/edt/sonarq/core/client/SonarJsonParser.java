/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import ru.jimmo.edt.sonarq.core.model.AlmBinding;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.CeTask;
import ru.jimmo.edt.sonarq.core.model.ComponentInfo;
import ru.jimmo.edt.sonarq.core.model.IssuesPage;
import ru.jimmo.edt.sonarq.core.model.ResultPage;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;

/** Parses SonarQube Web API JSON payloads into model objects. */
public final class SonarJsonParser
{
    private SonarJsonParser()
    {
    }

    /**
     * Parses one page of {@code /api/issues/search} response.
     *
     * @param json the response body, not {@code null}
     * @return the parsed page, never {@code null}
     */
    public static IssuesPage parseIssuesPage(String json)
    {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject paging = root.getAsJsonObject("paging"); //$NON-NLS-1$
        int total = paging != null ? asInt(paging, "total", 0) : 0; //$NON-NLS-1$
        int pageIndex = paging != null ? asInt(paging, "pageIndex", 1) : 1; //$NON-NLS-1$
        int pageSize = paging != null ? asInt(paging, "pageSize", 0) : 0; //$NON-NLS-1$
        List<SonarIssue> issues = new ArrayList<>();
        JsonArray array = root.getAsJsonArray("issues"); //$NON-NLS-1$
        if (array != null)
        {
            for (JsonElement element : array)
            {
                issues.add(parseIssue(element.getAsJsonObject()));
            }
        }
        return new IssuesPage(issues, total, pageIndex, pageSize);
    }

    /**
     * Parses {@code /api/project_branches/list} response.
     *
     * @param json the response body, not {@code null}
     * @return the branches, never {@code null}
     */
    public static List<BranchInfo> parseBranches(String json)
    {
        List<BranchInfo> result = new ArrayList<>();
        JsonArray array = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("branches"); //$NON-NLS-1$
        if (array != null)
        {
            for (JsonElement element : array)
            {
                JsonObject branch = element.getAsJsonObject();
                boolean main = branch.has("isMain") && branch.get("isMain").getAsBoolean(); //$NON-NLS-1$ //$NON-NLS-2$
                result.add(new BranchInfo(asString(branch, "name"), main, //$NON-NLS-1$
                    asString(branch, "analysisDate"))); //$NON-NLS-1$
            }
        }
        return result;
    }

    /**
     * Parses {@code /api/components/search} response.
     *
     * @param json the response body, not {@code null}
     * @return the components, never {@code null}
     */
    public static List<ComponentInfo> parseComponents(String json)
    {
        List<ComponentInfo> result = new ArrayList<>();
        JsonArray array = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("components"); //$NON-NLS-1$
        if (array != null)
        {
            for (JsonElement element : array)
            {
                JsonObject component = element.getAsJsonObject();
                String key = asString(component, "key"); //$NON-NLS-1$
                result.add(new ComponentInfo(key, asString(component, "name"))); //$NON-NLS-1$
            }
        }
        return result;
    }

    /**
     * Parses one page of {@code /api/components/search} response.
     *
     * @param json the response body, not {@code null}
     * @return the page, never {@code null}
     */
    public static ResultPage<ComponentInfo> parseComponentsPage(String json)
    {
        return parseComponentsPage(json, component -> new ComponentInfo(
            asString(component, "key"), //$NON-NLS-1$
            asString(component, "name"))); //$NON-NLS-1$
    }

    /**
     * Parses one page of {@code /api/components/tree} response into file paths.
     *
     * @param json the response body, not {@code null}
     * @return the page, never {@code null}
     */
    public static ResultPage<String> parseFilePathsPage(String json)
    {
        return parseComponentsPage(json, component -> asString(component, "path")); //$NON-NLS-1$
    }

    /**
     * Parses {@code /api/alm_settings/get_binding} response.
     *
     * @param json the response body, not {@code null}
     * @return the binding, never {@code null}
     */
    public static AlmBinding parseAlmBinding(String json)
    {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        return new AlmBinding(asString(root, "alm"), asString(root, "repository"), //$NON-NLS-1$ //$NON-NLS-2$
            asString(root, "repositoryUrl")); //$NON-NLS-1$
    }

    /**
     * Parses {@code /api/languages/list} response.
     *
     * @param json the response body, not {@code null}
     * @return the language keys, never {@code null}; empty if the server reports none
     */
    public static Set<String> parseLanguages(String json)
    {
        Set<String> result = new LinkedHashSet<>();
        JsonArray array = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("languages"); //$NON-NLS-1$
        if (array != null)
        {
            for (JsonElement element : array)
            {
                result.add(asString(element.getAsJsonObject(), "key")); //$NON-NLS-1$
            }
        }
        return result;
    }

    /**
     * Parses {@code /api/ce/task} response.
     *
     * @param json the response body, not {@code null}
     * @return the task status, never {@code null}
     */
    public static CeTask parseCeTask(String json)
    {
        JsonObject task = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("task"); //$NON-NLS-1$
        if (task == null)
        {
            return new CeTask("", ""); //$NON-NLS-1$ //$NON-NLS-2$
        }
        return new CeTask(asString(task, "status"), asString(task, "errorMessage")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /**
     * Parses the server edition from a {@code /api/navigation/global} response.
     *
     * @param json the response body, not {@code null}
     * @return the edition in lower case, e.g. {@code "community"}; empty when the field is absent or null
     */
    public static String parseEdition(String json)
    {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        return asString(root, "edition").toLowerCase(Locale.ROOT); //$NON-NLS-1$
    }

    /**
     * Parses {@code /api/authentication/validate} response.
     *
     * @param json the response body, not {@code null}
     * @return the {@code valid} flag
     * @throws IllegalStateException if the answer has no such flag
     */
    public static boolean parseTokenValid(String json)
    {
        JsonElement valid = JsonParser.parseString(json).getAsJsonObject().get("valid"); //$NON-NLS-1$
        if (valid == null)
        {
            throw new IllegalStateException("No \"valid\" member"); //$NON-NLS-1$
        }
        return valid.getAsBoolean();
    }

    private static <T> ResultPage<T> parseComponentsPage(String json, Function<JsonObject, T> item)
    {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        List<T> items = new ArrayList<>();
        // Always present in a real answer; without it the text is not from this endpoint.
        for (JsonElement element : root.getAsJsonArray("components")) //$NON-NLS-1$
        {
            items.add(item.apply(element.getAsJsonObject()));
        }
        JsonObject paging = root.getAsJsonObject("paging"); //$NON-NLS-1$
        return paging == null ? new ResultPage<>(items, 1, items.size(), items.size())
            : new ResultPage<>(items, asInt(paging, "pageIndex", 1), //$NON-NLS-1$
                asInt(paging, "pageSize", items.size()), //$NON-NLS-1$
                asInt(paging, "total", items.size())); //$NON-NLS-1$
    }

    /** Parses one issue; the answer has a line hash and a text range only for an issue with a line. */
    static SonarIssue parseIssue(JsonObject issue)
    {
        return new SonarIssue(
            asString(issue, "key"), //$NON-NLS-1$
            asString(issue, "rule"), //$NON-NLS-1$
            SonarSeverity.fromJson(asString(issue, "severity")), //$NON-NLS-1$
            SonarIssueType.fromJson(asString(issue, "type")), //$NON-NLS-1$
            asString(issue, "component"), //$NON-NLS-1$
            asString(issue, "message"), //$NON-NLS-1$
            asInt(issue, "line", 0)) //$NON-NLS-1$
                .withLocation(parseRange(issue), asString(issue, "hash")); //$NON-NLS-1$
    }

    /** Returns the "textRange" of an issue or a hotspot, or {@code null} when it has none. */
    static TextRange parseRange(JsonObject owner)
    {
        JsonElement range = owner.get("textRange"); //$NON-NLS-1$
        if (range == null || !range.isJsonObject())
        {
            return null;
        }
        JsonObject object = range.getAsJsonObject();
        int startLine = asInt(object, "startLine", 0); //$NON-NLS-1$
        if (startLine < 1)
        {
            return null;
        }
        return new TextRange(startLine, asInt(object, "startOffset", 0), //$NON-NLS-1$
            asInt(object, "endLine", startLine), asInt(object, "endOffset", 0)); //$NON-NLS-1$ //$NON-NLS-2$
    }

    static String asString(JsonObject object, String member)
    {
        JsonElement value = object.get(member);
        return value != null && !value.isJsonNull() ? value.getAsString() : ""; //$NON-NLS-1$
    }

    static int asInt(JsonObject object, String member, int defaultValue)
    {
        JsonElement value = object.get(member);
        return value != null && !value.isJsonNull() ? value.getAsInt() : defaultValue;
    }
}
