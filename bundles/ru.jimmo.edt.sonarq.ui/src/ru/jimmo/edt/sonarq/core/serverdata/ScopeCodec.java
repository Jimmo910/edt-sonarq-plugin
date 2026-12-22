/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Optional;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;

/** Writes a scope as JSON and reads it back. */
final class ScopeCodec
{
    private static final String PROJECT = "project"; //$NON-NLS-1$

    private static final String BRANCH = "branch"; //$NON-NLS-1$

    private static final String SUPPORTED = "branchesSupported"; //$NON-NLS-1$

    private static final String REASON = "reason"; //$NON-NLS-1$

    private static final String BASE = "base"; //$NON-NLS-1$

    private static final String MERGE_REQUEST = "mergeRequest"; //$NON-NLS-1$

    private static final String KEY = "key"; //$NON-NLS-1$

    private static final String TITLE = "title"; //$NON-NLS-1$

    private static final String TARGET = "target"; //$NON-NLS-1$

    private static final String DATE = "date"; //$NON-NLS-1$

    private static final String URL = "url"; //$NON-NLS-1$

    private ScopeCodec()
    {
    }

    static String write(ServerScope scope)
    {
        JsonObject root = new JsonObject();
        root.addProperty(PROJECT, scope.projectKey());
        root.addProperty(BRANCH, scope.branch());
        root.addProperty(SUPPORTED, Boolean.valueOf(scope.branchesSupported()));
        root.addProperty(REASON, scope.reason().name());
        root.addProperty(BASE, scope.baseBranch());
        MergeRequestInfo request = scope.mergeRequest();
        if (request != null)
        {
            JsonObject object = new JsonObject();
            object.addProperty(KEY, request.key());
            object.addProperty(TITLE, request.title());
            object.addProperty(BRANCH, request.branch());
            object.addProperty(BASE, request.base());
            object.addProperty(TARGET, request.target());
            object.addProperty(DATE, request.analysisDate());
            object.addProperty(URL, request.url());
            root.add(MERGE_REQUEST, object);
        }
        return root.toString();
    }

    /**
     * @param json the written scope, not {@code null}
     * @return the scope, empty when the text is malformed
     */
    static Optional<ServerScope> read(String json)
    {
        try
        {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonObject object = root.getAsJsonObject(MERGE_REQUEST);
            MergeRequestInfo request = object == null ? null
                : new MergeRequestInfo(string(object, KEY), string(object, TITLE), string(object, BRANCH),
                    string(object, BASE), string(object, TARGET), string(object, DATE), string(object, URL));
            return Optional.of(new ServerScope(string(root, PROJECT), string(root, BRANCH),
                root.get(SUPPORTED).getAsBoolean(), request, ServerScope.Reason.valueOf(string(root, REASON)),
                string(root, BASE), false));
        }
        catch (RuntimeException e)
        {
            // Gson has a different unchecked exception for each defect.
            return Optional.empty();
        }
    }

    private static String string(JsonObject object, String member)
    {
        return object.get(member).getAsString();
    }
}
