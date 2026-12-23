/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import ru.jimmo.edt.sonarq.core.client.FailureNote;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;

/** Writes a layer with all its issues as JSON and reads it back. */
final class LayerCodec
{
    private static final String SOURCE = "source"; //$NON-NLS-1$

    private static final String TOTAL = "total"; //$NON-NLS-1$

    private static final String LOADED_AT = "loadedAt"; //$NON-NLS-1$

    private static final String ANALYSIS = "analysis"; //$NON-NLS-1$

    private static final String DATE = "date"; //$NON-NLS-1$

    private static final String REVISION = "revision"; //$NON-NLS-1$

    private static final String HOTSPOTS = "hotspots"; //$NON-NLS-1$

    private static final String CARRIED_OVER = "carriedOver"; //$NON-NLS-1$

    private static final String ISSUES = "issues"; //$NON-NLS-1$

    private LayerCodec()
    {
    }

    static String write(LoadedLayer layer)
    {
        ServerIssues issues = layer.issues();
        JsonObject root = new JsonObject();
        root.addProperty(SOURCE, issues.source());
        root.addProperty(TOTAL, Integer.valueOf(issues.serverTotal()));
        root.addProperty(LOADED_AT, issues.loadedAt().toString());
        root.addProperty(ANALYSIS, layer.analysis().key());
        root.addProperty(DATE, layer.analysis().date());
        if (layer.analysis().revision() != null)
        {
            root.addProperty(REVISION, layer.analysis().revision());
        }
        if (issues.hotspots() != null)
        {
            root.addProperty(HOTSPOTS, issues.hotspots().name());
        }
        JsonObject carriedOver = new JsonObject();
        issues.carriedOver().forEach(carriedOver::addProperty);
        root.add(CARRIED_OVER, carriedOver);
        JsonArray list = new JsonArray();
        issues.issues().forEach(issue -> list.add(IssueCodec.write(issue)));
        root.add(ISSUES, list);
        return root.toString();
    }

    /**
     * @param json the written layer, not {@code null}
     * @param scope the scope of the layer, not {@code null}
     * @return the layer, empty when the text is malformed
     */
    static Optional<LoadedLayer> read(String json, AnalysedScope scope)
    {
        try
        {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            String revision = root.has(REVISION) ? root.get(REVISION).getAsString() : null;
            AnalysisStamp analysis =
                new AnalysisStamp(root.get(ANALYSIS).getAsString(), root.get(DATE).getAsString(), revision);
            Completeness hotspots =
                root.has(HOTSPOTS) ? Completeness.valueOf(root.get(HOTSPOTS).getAsString()) : null;
            Map<String, String> carriedOver = new HashMap<>();
            root.getAsJsonObject(CARRIED_OVER).entrySet()
                .forEach(entry -> carriedOver.put(entry.getKey(), entry.getValue().getAsString()));
            List<SonarIssue> list = new ArrayList<>();
            for (JsonElement issue : root.getAsJsonArray(ISSUES))
            {
                list.add(IssueCodec.read(issue.getAsJsonArray()));
            }
            ServerIssues issues = new ServerIssues(root.get(SOURCE).getAsString(), analysis.identity(scope),
                revision, list, Completeness.COMPLETE, hotspots, carriedOver, root.get(TOTAL).getAsInt(),
                Instant.parse(root.get(LOADED_AT).getAsString()));
            return Optional.of(new LoadedLayer(scope, issues, analysis, null, null, FailureNote.NONE, 0));
        }
        catch (RuntimeException e)
        {
            // Gson and the parsers of the values have a different unchecked exception for each defect.
            return Optional.empty();
        }
    }
}
