/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import com.sun.net.httpserver.HttpExchange;

import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClient;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;

/** A project on a stub server that searches, counts and limits its issues as SonarQube does. */
final class StubProject implements AutoCloseable
{
    static final String KEY = "trade";

    static final String REVISION = "0123456789012345678901234567890123456789";

    record Item(String key, String severity, String type, String rule, String directory)
    {
    }

    final StubSonarServer server = new StubSonarServer();

    final List<Item> items = new ArrayList<>();

    /** Extra JSON members of every issue. */
    String issueFields = "";

    /** The key of the last analysis; every request for it takes the next one, the last one stays. May be empty. */
    final List<String> analyses = new ArrayList<>(List.of("A1"));

    /** How many values of a facet the server counts. */
    int facetLimit = 100;

    /** The page that fails with status 500, 0 for none. */
    volatile int failingPage;

    int hotspotStatus = 200;

    volatile int hotspots;

    int analysesStatus = 200;

    /** Whether the branch has no issues. */
    boolean onlyInMergeRequests;

    /** Runs before page 2 of the issues is answered. */
    volatile Runnable beforePage2 = () ->
    {
    };

    /** Runs before page 2 of the hotspots is answered. */
    volatile Runnable beforeHotspotPage2 = () ->
    {
    };

    final AtomicInteger parallel = new AtomicInteger();

    final AtomicInteger mostParallel = new AtomicInteger();

    volatile long pauseMillis;

    private boolean disconnected;

    private final SonarHttpClient http = new SonarHttpClient(SonarConnection.of(server.url(), "secret-token", 10));

    final SonarDataClient client = new SonarDataClient(http);

    StubProject() throws IOException
    {
        server.respond("/api/server/version", 200, "2026.3");
        server.on("/api/project_analyses/search", exchange -> StubSonarServer.answer(exchange, analysesStatus,
            analyses.isEmpty() ? "{\"analyses\":[]}" : "{\"analyses\":[{\"key\":\"" + nextAnalysis()
                + "\",\"date\":\"2026-01-01\",\"revision\":\"" + REVISION + "\"}]}"));
        server.on("/api/issues/search", this::search);
        server.on("/api/hotspots/search", this::searchHotspots);
    }

    /** Adds issues that differ only in the key. */
    void add(int count, String severity, String type, String rule, String directory)
    {
        for (int i = 0; i < count; i++)
        {
            items.add(new Item("I" + items.size(), severity, type, rule, directory));
        }
    }

    long requests(String path)
    {
        return server.requests().stream().filter(request -> request.startsWith(path)).count();
    }

    private synchronized String nextAnalysis()
    {
        return analyses.size() > 1 ? analyses.remove(0) : analyses.get(0);
    }

    static Map<String, String> query(HttpExchange exchange)
    {
        Map<String, String> result = new HashMap<>();
        for (String pair : exchange.getRequestURI().getRawQuery().split("&"))
        {
            int sign = pair.indexOf('=');
            result.put(pair.substring(0, sign),
                URLDecoder.decode(pair.substring(sign + 1), StandardCharsets.UTF_8));
        }
        return result;
    }

    private void search(HttpExchange exchange) throws IOException
    {
        mostParallel.accumulateAndGet(parallel.incrementAndGet(), Math::max);
        try
        {
            pause();
            answerSearch(exchange, query(exchange));
        }
        finally
        {
            parallel.decrementAndGet();
        }
    }

    private void pause()
    {
        try
        {
            Thread.sleep(pauseMillis);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    private void answerSearch(HttpExchange exchange, Map<String, String> query) throws IOException
    {
        int page = Integer.parseInt(query.get("p"));
        int size = Integer.parseInt(query.get("ps"));
        if (page == failingPage)
        {
            StubSonarServer.answer(exchange, 500, "{}");
            return;
        }
        if (page * size > 10_000)
        {
            StubSonarServer.answer(exchange, 400, "{}");
            return;
        }
        if (page == 2)
        {
            beforePage2.run();
        }
        boolean none = onlyInMergeRequests && !query.containsKey("pullRequest");
        List<Item> found = items.stream()
            .filter(item -> !none && matches(query, "severities", item.severity())
                && matches(query, "types", item.type())
                && matches(query, "rules", item.rule()) && matches(query, "directories", item.directory()))
            .toList();
        List<String> issues = found.stream().skip((long)(page - 1) * size).limit(size).map(this::json).toList();
        StubSonarServer.answer(exchange, 200, "{\"paging\":{\"total\":" + found.size() + "},\"issues\":["
            + String.join(",", issues) + "]" + facet(found, query.get("facets")) + "}");
    }

    private static boolean matches(Map<String, String> query, String parameter, String value)
    {
        return !query.containsKey(parameter) || query.get(parameter).equals(value);
    }

    private String json(Item item)
    {
        return "{\"key\":\"" + item.key() + "\",\"rule\":\"" + item.rule() + "\",\"severity\":\"" + item.severity()
            + "\",\"type\":\"" + item.type() + "\",\"component\":\"" + KEY + ":" + item.directory()
            + "/Module.bsl\",\"message\":\"m\",\"line\":1" + issueFields + "}";
    }

    private String facet(List<Item> found, String name)
    {
        if (name == null)
        {
            return "";
        }
        Function<Item, String> property = switch (name)
        {
            case "severities" -> Item::severity;
            case "types" -> Item::type;
            case "rules" -> Item::rule;
            default -> Item::directory;
        };
        Map<String, Integer> counts = new LinkedHashMap<>();
        found.forEach(item -> counts.merge(property.apply(item), 1, Integer::sum));
        List<String> values = counts.entrySet().stream()
            .sorted(Comparator.comparing((Map.Entry<String, Integer> entry) -> -entry.getValue())).limit(facetLimit)
            .map(entry -> "{\"val\":\"" + entry.getKey() + "\",\"count\":" + entry.getValue() + "}").toList();
        return ",\"facets\":[{\"property\":\"" + name + "\",\"values\":[" + String.join(",", values) + "]}]";
    }

    private void searchHotspots(HttpExchange exchange) throws IOException
    {
        int page = Integer.parseInt(query(exchange).get("p"));
        if (page == 2)
        {
            beforeHotspotPage2.run();
        }
        List<String> found = new ArrayList<>();
        for (int i = (page - 1) * 500; i < Math.min(hotspots, page * 500); i++)
        {
            found.add("{\"key\":\"H" + i + "\",\"component\":\"" + KEY + ":src/Module.bsl\","
                + "\"vulnerabilityProbability\":\"LOW\",\"status\":\"TO_REVIEW\"}");
        }
        StubSonarServer.answer(exchange, hotspotStatus,
            "{\"paging\":{\"total\":" + hotspots + "},\"hotspots\":[" + String.join(",", found) + "]}");
    }

    /** Stops the server, as when the network is gone. */
    void disconnect()
    {
        if (!disconnected)
        {
            disconnected = true;
            server.close();
        }
    }

    @Override
    public void close()
    {
        http.close();
        disconnect();
    }
}
