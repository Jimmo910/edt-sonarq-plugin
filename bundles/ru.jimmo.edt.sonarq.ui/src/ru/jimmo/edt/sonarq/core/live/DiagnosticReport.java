/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/**
 * The parsed answer to {@code textDocument/diagnostic}.
 *
 * @param diagnostics the findings without those of hidden rules
 * @param parseError whether the engine has found a syntax error
 */
record DiagnosticReport(List<LiveDiagnostic> diagnostics, boolean parseError)
{
    private static final int LSP_ERROR = 1;
    private static final int LSP_WARNING = 2;
    private static final int LSP_INFORMATION = 3;

    private static final String VALUE = "value"; //$NON-NLS-1$

    /**
     * Parses a full report.
     *
     * @param report the {@code result} of the answer, not {@code null}
     * @param configuration gives the severities and the hidden rules, not {@code null}
     * @return the parsed report, never {@code null}
     * @throws JsonParseException if it is not a full report
     */
    static DiagnosticReport parse(JsonElement report, LiveConfiguration configuration)
    {
        try
        {
            List<LiveDiagnostic> diagnostics = new ArrayList<>();
            boolean parseError = false;
            for (JsonElement item : report.getAsJsonObject().getAsJsonArray("items")) //$NON-NLS-1$
            {
                JsonObject diagnostic = item.getAsJsonObject();
                String name = code(diagnostic.get("code")); //$NON-NLS-1$
                String ruleKey = LiveConfigurations.RULE_PREFIX + name;
                parseError |= LiveConfigurations.PARSE_ERROR.equals(name);
                if (!configuration.hiddenRules().contains(ruleKey))
                {
                    SonarSeverity severity = configuration.severities().get(ruleKey);
                    diagnostics.add(new LiveDiagnostic(ruleKey,
                        severity != null ? severity : severity(diagnostic.get("severity")), //$NON-NLS-1$
                        text(diagnostic.get("message")), //$NON-NLS-1$
                        range(diagnostic.getAsJsonObject("range")))); //$NON-NLS-1$
                }
            }
            return new DiagnosticReport(diagnostics, parseError);
        }
        catch (RuntimeException e)
        {
            // Gson reports an absent member or one of an unexpected type as various unchecked exceptions.
            throw new JsonParseException("Malformed report", e); //$NON-NLS-1$
        }
    }

    /**
     * Reads a rule name; some servers wrap it into an object with a link.
     *
     * @param code the {@code code} member, not {@code null}
     * @return the name, never {@code null}
     */
    private static String code(JsonElement code)
    {
        return code.isJsonObject() ? code.getAsJsonObject().get(VALUE).getAsString() : code.getAsString();
    }

    /**
     * Reads a message; the protocol also allows an object with marked-up text.
     *
     * @param message the {@code message} member, not {@code null}
     * @return the text, never {@code null}
     */
    private static String text(JsonElement message)
    {
        return message.isJsonObject() ? message.getAsJsonObject().get(VALUE).getAsString() : message.getAsString();
    }

    private static SonarSeverity severity(JsonElement severity)
    {
        switch (severity != null && severity.isJsonPrimitive() ? severity.getAsInt() : 0)
        {
        case LSP_ERROR:
            return SonarSeverity.CRITICAL;
        case LSP_WARNING:
            return SonarSeverity.MAJOR;
        case LSP_INFORMATION:
            return SonarSeverity.MINOR;
        default:
            return SonarSeverity.INFO;
        }
    }

    private static LiveRange range(JsonObject range)
    {
        JsonObject start = range.getAsJsonObject("start"); //$NON-NLS-1$
        JsonObject end = range.getAsJsonObject("end"); //$NON-NLS-1$
        return new LiveRange(line(start), column(start), line(end), column(end));
    }

    private static int line(JsonObject position)
    {
        return position.get("line").getAsInt(); //$NON-NLS-1$
    }

    private static int column(JsonObject position)
    {
        return position.get("character").getAsInt(); //$NON-NLS-1$
    }
}
