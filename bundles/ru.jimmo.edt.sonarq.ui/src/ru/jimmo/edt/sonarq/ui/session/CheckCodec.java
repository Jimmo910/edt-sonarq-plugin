/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import ru.jimmo.edt.sonarq.core.localanalysis.LocalIssueProvider;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.serverdata.IssueCodec;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;

/**
 * Writes a {@link StoredCheck} as JSON and reads it back, piece by piece. The order of the members is fixed: first
 * comes what tells whether the rest is of use.
 */
final class CheckCodec
{
    static final int MAX_MODULES = 100_000;

    /** Changes with the format, which makes files of another version useless. */
    private static final int FORMAT = 2;

    /** The earlier format, which does not tell what was left out; still read, because a check takes long. */
    private static final int FORMAT_WITHOUT_LEFT_OUT = 1;

    private static final String FORMAT_MEMBER = "format"; //$NON-NLS-1$

    private static final String PROJECT = "project"; //$NON-NLS-1$

    private static final String FOLDER = "folder"; //$NON-NLS-1$

    private static final String ENGINE = "engine"; //$NON-NLS-1$

    private static final String RULES = "rules"; //$NON-NLS-1$

    private static final String HEAD = "head"; //$NON-NLS-1$

    private static final String STARTED_AT = "startedAt"; //$NON-NLS-1$

    private static final String SOURCE = "source"; //$NON-NLS-1$

    private static final String ANALYSIS = "analysis"; //$NON-NLS-1$

    private static final String COMPLETENESS = "completeness"; //$NON-NLS-1$

    private static final String TOTAL = "total"; //$NON-NLS-1$

    private static final String LEFT_OUT = "leftOut"; //$NON-NLS-1$

    private static final String LOADED_AT = "loadedAt"; //$NON-NLS-1$

    private static final String MODULES = "modules"; //$NON-NLS-1$

    private static final String KEPT = "kept"; //$NON-NLS-1$

    private static final String ISSUES = "issues"; //$NON-NLS-1$

    private CheckCodec()
    {
    }

    /**
     * @param output gets the text, not {@code null}
     * @param project the name of the project, not {@code null}
     * @param folder its folder, not {@code null}
     * @param check the check, not {@code null}
     * @throws IOException if it cannot be written or is too big
     */
    static void write(Writer output, String project, String folder, StoredCheck check) throws IOException
    {
        ServerIssues issues = check.issues();
        if (check.modules().size() > MAX_MODULES || issues.issues().size() > LocalIssueProvider.MAX_ISSUES)
        {
            throw new IOException("The result of the check is too big to be kept"); //$NON-NLS-1$
        }
        JsonWriter json = new JsonWriter(output);
        json.beginObject();
        json.name(FORMAT_MEMBER).value(FORMAT);
        json.name(PROJECT).value(project);
        json.name(FOLDER).value(folder);
        json.name(ENGINE).value(check.conditions().engine());
        json.name(RULES).value(check.conditions().rules());
        json.name(HEAD).beginArray();
        if (check.head() != null)
        {
            json.value(check.head().branch()).value(check.head().commit());
        }
        json.endArray();
        json.name(STARTED_AT).value(check.startedAt().toString());
        json.name(SOURCE).value(issues.source());
        json.name(ANALYSIS).value(issues.analysisId());
        json.name(COMPLETENESS).value(issues.completeness().name());
        json.name(TOTAL).value(issues.serverTotal());
        writeLeftOut(json.name(LEFT_OUT), issues.leftOut());
        json.name(LOADED_AT).value(issues.loadedAt().toString());
        json.name(MODULES).beginArray();
        for (ModuleStamps.StoredModule module : check.modules())
        {
            json.value(module.path()).value(module.size()).value(module.millis()).value(module.hash());
        }
        json.endArray();
        json.name(KEPT).beginArray();
        for (String path : check.kept())
        {
            json.value(path);
        }
        json.endArray();
        json.name(ISSUES).beginArray();
        for (SonarIssue issue : issues.issues())
        {
            json.jsonValue(IssueCodec.write(issue).toString());
        }
        json.endArray();
        json.endObject();
        json.flush();
    }

    /**
     * Reads a check. Malformed text also leads to different unchecked exceptions.
     *
     * @param input the text, not {@code null}
     * @param project the name of the project, not {@code null}
     * @param folder its folder, not {@code null}
     * @param conditions the present conditions, not {@code null}
     * @return the check, or {@code null} when it is of another version, project or folder or was made under other
     *     conditions
     * @throws IOException if the text cannot be read, is malformed or is too big
     */
    static StoredCheck read(Reader input, String project, String folder, CheckConditions conditions)
        throws IOException
    {
        JsonReader json = new JsonReader(input);
        json.beginObject();
        int format = next(json, FORMAT_MEMBER).nextInt();
        if (format != FORMAT && format != FORMAT_WITHOUT_LEFT_OUT || !project.equals(next(json, PROJECT).nextString())
            || !folder.equals(next(json, FOLDER).nextString())
            || !conditions.engine().equals(next(json, ENGINE).nextString())
            || !conditions.rules().equals(next(json, RULES).nextString()))
        {
            return null;
        }
        next(json, HEAD).beginArray();
        GitHead head = json.hasNext() ? new GitHead(nullable(json), nullable(json)) : null;
        json.endArray();
        Instant startedAt = Instant.parse(next(json, STARTED_AT).nextString());
        String source = next(json, SOURCE).nextString();
        String analysis = next(json, ANALYSIS).nextString();
        Completeness completeness = Completeness.valueOf(next(json, COMPLETENESS).nextString());
        int total = next(json, TOTAL).nextInt();
        Map<SonarSeverity, Integer> leftOut = format == FORMAT ? readLeftOut(next(json, LEFT_OUT)) : null;
        Instant loadedAt = Instant.parse(next(json, LOADED_AT).nextString());
        List<ModuleStamps.StoredModule> modules = new ArrayList<>();
        next(json, MODULES).beginArray();
        while (json.hasNext())
        {
            limit(modules, MAX_MODULES);
            modules.add(new ModuleStamps.StoredModule(json.nextString(), json.nextLong(), json.nextLong(),
                json.nextString()));
        }
        json.endArray();
        List<String> kept = new ArrayList<>();
        next(json, KEPT).beginArray();
        while (json.hasNext())
        {
            limit(kept, MAX_MODULES);
            kept.add(json.nextString());
        }
        json.endArray();
        List<SonarIssue> issues = new ArrayList<>();
        next(json, ISSUES).beginArray();
        while (json.hasNext())
        {
            limit(issues, LocalIssueProvider.MAX_ISSUES);
            issues.add(IssueCodec.read(JsonParser.parseReader(json).getAsJsonArray()));
        }
        json.endArray();
        json.endObject();
        // Reads to the end, where the checksum of a compressed file is.
        if (json.peek() != JsonToken.END_DOCUMENT)
        {
            throw new IOException("Unexpected text after the check"); //$NON-NLS-1$
        }
        return new StoredCheck(conditions, head, startedAt, modules, kept, new ServerIssues(source, analysis, null,
            issues, completeness, Completeness.COMPLETE, Map.of(), total, loadedAt, leftOut));
    }

    private static void writeLeftOut(JsonWriter json, Map<SonarSeverity, Integer> leftOut) throws IOException
    {
        if (leftOut == null)
        {
            json.nullValue();
            return;
        }
        json.beginObject();
        for (Map.Entry<SonarSeverity, Integer> severity : leftOut.entrySet())
        {
            json.name(severity.getKey().name()).value(severity.getValue());
        }
        json.endObject();
    }

    private static Map<SonarSeverity, Integer> readLeftOut(JsonReader json) throws IOException
    {
        if (json.peek() == JsonToken.NULL)
        {
            json.nextNull();
            return null;
        }
        Map<SonarSeverity, Integer> leftOut = new EnumMap<>(SonarSeverity.class);
        json.beginObject();
        while (json.hasNext())
        {
            leftOut.put(SonarSeverity.valueOf(json.nextName()), json.nextInt());
        }
        json.endObject();
        return leftOut;
    }

    private static JsonReader next(JsonReader json, String member) throws IOException
    {
        if (!member.equals(json.nextName()))
        {
            throw new IOException("No " + member); //$NON-NLS-1$
        }
        return json;
    }

    private static String nullable(JsonReader json) throws IOException
    {
        if (json.peek() == JsonToken.NULL)
        {
            json.nextNull();
            return null;
        }
        return json.nextString();
    }

    private static void limit(List<?> read, int limit) throws IOException
    {
        if (read.size() >= limit)
        {
            throw new IOException("Too many values"); //$NON-NLS-1$
        }
    }
}
