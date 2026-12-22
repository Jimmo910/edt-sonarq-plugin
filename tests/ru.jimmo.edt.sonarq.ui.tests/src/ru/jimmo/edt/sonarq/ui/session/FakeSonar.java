/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;

import ru.jimmo.edt.sonarq.core.client.StubSonarServer;

/** A SonarQube server with one project, whose branches, merge requests and lists a test can change at any time. */
final class FakeSonar implements AutoCloseable
{
    static final String KEY = "trade";

    static final String RULE = "bsl-language-server:MagicNumber";

    record Issue(String key, String path, int line)
    {
    }

    record MergeRequest(String key, String branch, String target)
    {
    }

    final StubSonarServer http = new StubSonarServer();

    volatile String edition = "developer";

    /** The first one is the main branch. */
    final List<String> branches = new CopyOnWriteArrayList<>(List.of("main"));

    final List<MergeRequest> mergeRequests = new CopyOnWriteArrayList<>();

    /** The issues by branch or by "!" and the key of the merge request. */
    final Map<String, List<Issue>> issues = new ConcurrentHashMap<>();

    /** The analysed texts by the same name and the path. */
    final Map<String, String> sources = new ConcurrentHashMap<>();

    /** The keys of the analyses by the same name; "A1" when nothing is set, empty for a branch without analyses. */
    final Map<String, String> analyses = new ConcurrentHashMap<>();

    /** The status for a path of the API, 200 when nothing is set. */
    final Map<String, Integer> statuses = new ConcurrentHashMap<>();

    volatile String rulesUpdated = "1";

    final List<String> rules = new CopyOnWriteArrayList<>(List.of("MagicNumber"));

    /** Runs before the issues of a branch or merge request are given. */
    volatile Runnable beforeIssues = () ->
    {
    };

    /** Runs before the branches are given, which is before the quality profile is asked for. */
    volatile Runnable beforeBranches = () ->
    {
    };

    FakeSonar() throws IOException
    {
        http.respond("/api/server/version", 200, "2026.3");
        on("/api/navigation/global", query -> "{\"edition\":\"" + edition + "\"}");
        on("/api/project_branches/list", query ->
        {
            beforeBranches.run();
            return "{\"branches\":[" + branches.stream()
                .map(name -> "{\"name\":\"" + name + "\",\"isMain\":" + name.equals(branches.get(0)) + "}")
                .collect(Collectors.joining(",")) + "]}";
        });
        on("/api/project_pull_requests/list", query -> "{\"pullRequests\":[" + mergeRequests.stream()
            .map(request -> "{\"key\":\"" + request.key() + "\",\"title\":\"t\",\"branch\":\"" + request.branch()
                + "\",\"base\":\"" + request.target() + "\",\"target\":\"" + request.target()
                + "\",\"analysisDate\":\"" + analysis("!" + request.key()) + "\"}")
            .collect(Collectors.joining(",")) + "]}");
        on("/api/project_analyses/search", query -> analysis(scope(query)).isEmpty() ? "{\"analyses\":[]}"
            : "{\"analyses\":[{\"key\":\"" + analysis(scope(query)) + "\",\"date\":\"2026-01-01\"}]}");
        on("/api/issues/search", this::search);
        on("/api/hotspots/search", query -> "{\"paging\":{\"total\":0},\"hotspots\":[]}");
        on("/api/components/show", query -> "{\"component\":{\"key\":\"" + KEY + "\"}}");
        on("/api/qualityprofiles/search",
            query -> "{\"profiles\":[{\"key\":\"P\",\"name\":\"p\",\"rulesUpdatedAt\":\"" + rulesUpdated + "\"}]}");
        on("/api/rules/search", query -> profile());
        http.on("/api/sources/raw", exchange ->
        {
            Map<String, String> query = query(exchange);
            String path = query.get("key").substring(KEY.length() + 1);
            String text = sources.get(scope(query) + '/' + path);
            StubSonarServer.answer(exchange, status("/api/sources/raw", text != null ? 200 : 404),
                text != null ? text : "{}");
        });
    }

    /** Sets the only issues of a branch or merge request, each on its own line of a file. */
    void put(String scope, Issue... list)
    {
        issues.put(scope, List.of(list));
    }

    long requests(String path)
    {
        return http.requests().stream().filter(request -> request.startsWith(path)).count();
    }

    private void on(String path, Function<Map<String, String>, String> answer)
    {
        http.on(path, exchange ->
        {
            int status = status(path, 200);
            StubSonarServer.answer(exchange, status, status == 200 ? answer.apply(query(exchange)) : "{}");
        });
    }

    private int status(String path, int normal)
    {
        return statuses.getOrDefault(path, statuses.getOrDefault("*", normal));
    }

    private String analysis(String scope)
    {
        return analyses.getOrDefault(scope, "A1");
    }

    private String scope(Map<String, String> query)
    {
        return query.containsKey("pullRequest") ? "!" + query.get("pullRequest")
            : query.getOrDefault("branch", branches.get(0));
    }

    private static Map<String, String> query(HttpExchange exchange)
    {
        Map<String, String> result = new HashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        for (String pair : raw != null ? raw.split("&") : new String[0])
        {
            int sign = pair.indexOf('=');
            result.put(pair.substring(0, sign), URLDecoder.decode(pair.substring(sign + 1), StandardCharsets.UTF_8));
        }
        return result;
    }

    private String search(Map<String, String> query)
    {
        beforeIssues.run();
        List<String> found = new ArrayList<>();
        for (Issue issue : issues.getOrDefault(scope(query), List.of()))
        {
            JsonObject json = new JsonObject();
            json.addProperty("key", issue.key());
            json.addProperty("rule", RULE);
            json.addProperty("severity", "MAJOR");
            json.addProperty("type", "CODE_SMELL");
            json.addProperty("component", KEY + ':' + issue.path());
            json.addProperty("message", FakeEngines.MESSAGE);
            json.addProperty("line", issue.line());
            found.add(json.toString());
        }
        return "{\"paging\":{\"total\":" + found.size() + "},\"issues\":[" + String.join(",", found)
            + "],\"facets\":[{\"property\":\"severities\",\"values\":[{\"val\":\"MAJOR\",\"count\":" + found.size()
            + "}]}]}";
    }

    private String profile()
    {
        Map<String, String> actives = new TreeMap<>();
        rules.forEach(rule -> actives.put("bsl-language-server:" + rule,
            "[{\"qProfile\":\"P\",\"severity\":\"MAJOR\",\"params\":[]}]"));
        return "{\"paging\":{\"total\":" + rules.size() + "},\"rules\":[" + actives.keySet().stream()
            .map(key -> "{\"key\":\"" + key + "\",\"severity\":\"MAJOR\",\"params\":[]}")
            .collect(Collectors.joining(",")) + "],\"actives\":{" + actives.entrySet().stream()
            .map(entry -> "\"" + entry.getKey() + "\":" + entry.getValue()).collect(Collectors.joining(","))
            + "}}";
    }

    @Override
    public void close()
    {
        http.close();
    }
}
