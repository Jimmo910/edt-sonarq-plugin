/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import com.google.gson.JsonArray;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;

/** Writes an issue as JSON and reads it back. It is an array without names, as there may be thousands of issues. */
public final class IssueCodec
{
    private static final int FIELDS = 8;

    private IssueCodec()
    {
    }

    /**
     * @param issue the issue, not {@code null}
     * @return its values without the line anchor, never {@code null}
     */
    public static JsonArray write(SonarIssue issue)
    {
        JsonArray values = new JsonArray();
        values.add(issue.key());
        values.add(issue.ruleKey());
        values.add(issue.severity().name());
        values.add(issue.type().name());
        values.add(issue.componentKey());
        values.add(issue.message());
        values.add(Integer.valueOf(issue.line()));
        values.add(issue.lineHash());
        TextRange range = issue.range();
        if (range != null)
        {
            values.add(Integer.valueOf(range.startLine()));
            values.add(Integer.valueOf(range.startColumn()));
            values.add(Integer.valueOf(range.endLine()));
            values.add(Integer.valueOf(range.endColumn()));
        }
        return values;
    }

    /**
     * Reads what {@link #write} made. Malformed values lead to different unchecked exceptions.
     *
     * @param values the values, not {@code null}
     * @return the issue, never {@code null}
     */
    public static SonarIssue read(JsonArray values)
    {
        TextRange range = values.size() == FIELDS ? null
            : new TextRange(values.get(8).getAsInt(), values.get(9).getAsInt(), values.get(10).getAsInt(),
                values.get(11).getAsInt());
        return new SonarIssue(values.get(0).getAsString(), values.get(1).getAsString(),
            SonarSeverity.valueOf(values.get(2).getAsString()), SonarIssueType.valueOf(values.get(3).getAsString()),
            values.get(4).getAsString(), values.get(5).getAsString(), values.get(6).getAsInt())
                .withLocation(range, values.get(7).getAsString());
    }
}
