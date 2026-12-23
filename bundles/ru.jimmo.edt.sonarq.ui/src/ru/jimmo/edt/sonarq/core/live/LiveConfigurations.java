/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import ru.jimmo.edt.sonarq.core.checks.CategoryEntry;
import ru.jimmo.edt.sonarq.core.checks.DiagnosticCategories;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Makes a {@link LiveConfiguration} from a quality profile of the server or from local settings. */
public final class LiveConfigurations
{
    /** The repository of the rules the live engine knows, as the prefix of a rule key. */
    public static final String RULE_PREFIX = "bsl-language-server:"; //$NON-NLS-1$

    /** The rule that reports a syntax error; the engine always evaluates it. */
    static final String PARSE_ERROR = "ParseError"; //$NON-NLS-1$

    /**
     * Rules that give false findings in live analysis; the check of the whole project has them. Sorted, because the
     * order gets into the configuration and its fingerprint.
     *
     * <p>The first four look for methods in other modules, which are empty in the mirror. The others compare the text
     * with properties of the metadata, which the engine reads only when it starts: after a change of both, such as
     * another name of a handler, they would report the right text.
     */
    static final SortedSet<String> ALWAYS_OFF = Collections.unmodifiableSortedSet(new TreeSet<>(List.of(
        "MissingCommonModuleMethod", "MissingEventSubscriptionHandler", //$NON-NLS-1$ //$NON-NLS-2$
        "ScheduledJobHandler", "UnknownMember", //$NON-NLS-1$ //$NON-NLS-2$
        "QueryToMissingMetadata", "UnsafeFindByCode", //$NON-NLS-1$ //$NON-NLS-2$
        "WrongHttpServiceHandler", "WrongWebServiceHandler"))); //$NON-NLS-1$ //$NON-NLS-2$

    private static final String DIAGNOSTICS = "diagnostics"; //$NON-NLS-1$
    private static final String PARAMETERS = "parameters"; //$NON-NLS-1$
    private static final String MODE = "mode"; //$NON-NLS-1$
    private static final String MODE_ONLY = "only"; //$NON-NLS-1$
    private static final String MODE_EXCEPT = "except"; //$NON-NLS-1$
    private static final String MODE_OFF = "off"; //$NON-NLS-1$
    private static final String MODE_ALL = "all"; //$NON-NLS-1$
    private static final String LANGUAGE = "language"; //$NON-NLS-1$
    private static final String RULES = "rules"; //$NON-NLS-1$
    private static final String ACTIVES = "actives"; //$NON-NLS-1$
    private static final String PARAMS = "params"; //$NON-NLS-1$
    private static final String KEY = "key"; //$NON-NLS-1$
    private static final String VALUE = "value"; //$NON-NLS-1$
    private static final String TYPE = "type"; //$NON-NLS-1$
    private static final String SEVERITY = "severity"; //$NON-NLS-1$
    private static final String PROFILE = "qProfile"; //$NON-NLS-1$
    private static final String TOTAL = "total"; //$NON-NLS-1$
    private static final String PAGING = "paging"; //$NON-NLS-1$
    private static final String EMPTY = ""; //$NON-NLS-1$

    private LiveConfigurations()
    {
    }

    /**
     * Converts the active rules of a quality profile.
     *
     * @param pages the answers of {@code api/rules/search?activation=true&qprofile=KEY&f=actives,params}, all
     *     pages, not {@code null}
     * @param profileKey the key of the profile, not {@code null}
     * @param language the language of the messages, {@code ru} or {@code en}, not {@code null}
     * @return the configuration, never {@code null}
     * @throws JsonParseException if an answer is malformed or pages are missing
     */
    public static LiveConfiguration fromProfile(List<String> pages, String profileKey, String language)
    {
        Map<String, JsonObject> rules = new TreeMap<>();
        Map<String, JsonObject> actives = new HashMap<>();
        int total = 0;
        try
        {
            for (String page : pages)
            {
                JsonObject root = JsonParser.parseString(page).getAsJsonObject();
                total = Math.max(total, total(root));
                for (JsonElement rule : root.getAsJsonArray(RULES))
                {
                    rules.put(rule.getAsJsonObject().get(KEY).getAsString(), rule.getAsJsonObject());
                }
                collectActives(root.getAsJsonObject(ACTIVES), profileKey, actives);
            }
            if (rules.size() < total)
            {
                throw new JsonParseException("Pages are missing: " + rules.size() + " of " //$NON-NLS-1$ //$NON-NLS-2$
                    + total + " rules"); //$NON-NLS-1$
            }
            return convert(rules, actives, language);
        }
        catch (JsonParseException e)
        {
            throw e;
        }
        catch (RuntimeException e)
        {
            // Gson reports an absent member or one of an unexpected type as various unchecked exceptions.
            throw new JsonParseException("Malformed list of rules", e); //$NON-NLS-1$
        }
    }

    private static int total(JsonObject root)
    {
        JsonElement paging = root.get(PAGING);
        JsonElement total = paging != null ? paging.getAsJsonObject().get(TOTAL) : root.get(TOTAL);
        return total != null ? total.getAsInt() : 0;
    }

    private static void collectActives(JsonObject page, String profileKey, Map<String, JsonObject> actives)
    {
        for (Map.Entry<String, JsonElement> rule : page.entrySet())
        {
            for (JsonElement activation : rule.getValue().getAsJsonArray())
            {
                if (profileKey.equals(string(activation.getAsJsonObject(), PROFILE)))
                {
                    actives.put(rule.getKey(), activation.getAsJsonObject());
                }
            }
        }
    }

    private static LiveConfiguration convert(Map<String, JsonObject> rules, Map<String, JsonObject> actives,
        String language)
    {
        JsonObject parameters = new JsonObject();
        Map<String, SonarSeverity> severities = new HashMap<>();
        Set<String> evaluated = new HashSet<>();
        Set<String> notEvaluated = new HashSet<>();
        for (Map.Entry<String, JsonObject> entry : rules.entrySet())
        {
            String ruleKey = entry.getKey();
            JsonObject active = actives.get(ruleKey);
            if (active == null)
            {
                continue;
            }
            String severity = string(active, SEVERITY);
            severities.put(ruleKey,
                SonarSeverity.fromJson(severity.isEmpty() ? string(entry.getValue(), SEVERITY) : severity));
            String name = ruleKey.startsWith(RULE_PREFIX) ? ruleKey.substring(RULE_PREFIX.length()) : EMPTY;
            if (name.isEmpty() || ALWAYS_OFF.contains(name))
            {
                notEvaluated.add(ruleKey);
                continue;
            }
            evaluated.add(ruleKey);
            JsonObject values = parameters(entry.getValue(), active);
            parameters.add(name, values.size() == 0 ? new JsonPrimitive(Boolean.TRUE) : values);
        }
        Set<String> hidden = prefixed(ALWAYS_OFF);
        if (!parameters.has(PARSE_ERROR))
        {
            parameters.addProperty(PARSE_ERROR, Boolean.TRUE);
            hidden.add(RULE_PREFIX + PARSE_ERROR);
        }
        JsonObject diagnostics = new JsonObject();
        diagnostics.addProperty(MODE, MODE_ONLY);
        diagnostics.add(PARAMETERS, parameters);
        JsonObject root = new JsonObject();
        root.addProperty(LANGUAGE, language);
        root.add(DIAGNOSTICS, diagnostics);
        applyLiveSettings(root, diagnostics);
        return LiveConfiguration.of(root.toString(), severities, evaluated, notEvaluated, hidden);
    }

    /**
     * Converts the parameters of an active rule to the types the engine expects. A parameter whose type is not
     * known or whose value does not fit is left out and keeps the default of the engine: a value of a wrong type
     * would break the analysis of every module.
     *
     * @param rule the description of the rule, not {@code null}
     * @param active its activation in the profile, not {@code null}
     * @return the parameters by name, never {@code null}
     */
    private static JsonObject parameters(JsonObject rule, JsonObject active)
    {
        Map<String, String> types = new HashMap<>();
        for (JsonElement parameter : array(rule, PARAMS))
        {
            types.put(string(parameter.getAsJsonObject(), KEY), string(parameter.getAsJsonObject(), TYPE));
        }
        Map<String, JsonPrimitive> values = new TreeMap<>();
        for (JsonElement parameter : array(active, PARAMS))
        {
            JsonObject object = parameter.getAsJsonObject();
            String name = string(object, KEY);
            JsonPrimitive value = object.has(VALUE) ? typed(types.get(name), string(object, VALUE)) : null;
            if (value != null)
            {
                values.put(name, value);
            }
        }
        JsonObject result = new JsonObject();
        values.forEach(result::add);
        return result;
    }

    private static JsonPrimitive typed(String type, String value)
    {
        if (type == null)
        {
            return null;
        }
        try
        {
            switch (type)
            {
            case "BOOLEAN": //$NON-NLS-1$
                return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value) //$NON-NLS-1$ //$NON-NLS-2$
                    ? new JsonPrimitive(Boolean.valueOf(value)) : null;
            case "INTEGER": //$NON-NLS-1$
                return new JsonPrimitive(Integer.valueOf(value.strip()));
            case "FLOAT": //$NON-NLS-1$
                return new JsonPrimitive(new BigDecimal(value.strip()));
            case "STRING": //$NON-NLS-1$
            case "TEXT": //$NON-NLS-1$
                return new JsonPrimitive(value);
            default:
                return null;
            }
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }

    /**
     * Makes the configuration of a project without a server. The project's own configuration file has priority,
     * as in the full local analysis; the disabled diagnostics are used when there is none.
     *
     * @param disabledRules the names of the diagnostics switched off in the settings, not {@code null}
     * @param projectConfiguration the content of the project's {@code .bsl-language-server.json}, or {@code null}
     * @param language the language of the messages when the project's file does not name one, not {@code null}
     * @return the configuration, never {@code null}
     * @throws JsonParseException if {@code projectConfiguration} is malformed
     */
    public static LiveConfiguration fromLocalSettings(Collection<String> disabledRules, String projectConfiguration,
        String language)
    {
        try
        {
            JsonObject root = projectConfiguration != null
                ? JsonParser.parseString(projectConfiguration).getAsJsonObject() : new JsonObject();
            if (!root.has(LANGUAGE))
            {
                root.addProperty(LANGUAGE, language);
            }
            // Both name places relative to the project; the engine works in the mirror.
            root.remove("configurationRoot"); //$NON-NLS-1$
            root.remove("traceLog"); //$NON-NLS-1$
            JsonObject diagnostics = object(root, DIAGNOSTICS);
            JsonObject parameters = object(diagnostics, PARAMETERS);
            if (projectConfiguration == null)
            {
                disabledRules.stream().sorted().forEach(name -> parameters.addProperty(name, Boolean.FALSE));
            }
            return complete(root, diagnostics, parameters);
        }
        catch (JsonParseException e)
        {
            throw e;
        }
        catch (RuntimeException e)
        {
            throw new JsonParseException("Malformed configuration file", e); //$NON-NLS-1$
        }
    }

    private static LiveConfiguration complete(JsonObject root, JsonObject diagnostics, JsonObject parameters)
    {
        String mode = string(diagnostics, MODE).toLowerCase(Locale.ROOT);
        Set<String> evaluated = new HashSet<>();
        for (CategoryEntry rule : DiagnosticCategories.load().all())
        {
            if (!ALWAYS_OFF.contains(rule.key()) && isEvaluated(mode, parameters.get(rule.key())))
            {
                evaluated.add(RULE_PREFIX + rule.key());
            }
        }
        Set<String> hidden = prefixed(ALWAYS_OFF);
        if (!MODE_OFF.equals(mode))
        {
            if (!isEvaluated(mode, parameters.get(PARSE_ERROR)))
            {
                hidden.add(RULE_PREFIX + PARSE_ERROR);
                evaluated.remove(RULE_PREFIX + PARSE_ERROR);
                parameters.remove(PARSE_ERROR);
                if (MODE_ONLY.equals(mode))
                {
                    parameters.addProperty(PARSE_ERROR, Boolean.TRUE);
                }
            }
            for (String name : ALWAYS_OFF)
            {
                parameters.addProperty(name, Boolean.FALSE);
            }
        }
        applyLiveSettings(root, diagnostics);
        return LiveConfiguration.of(root.toString(), Map.of(), evaluated, prefixed(ALWAYS_OFF), hidden);
    }

    /**
     * Repeats the choice of the language server for a rule that is on by default.
     *
     * @param mode the {@code diagnostics.mode} in lower case, empty for the default, not {@code null}
     * @param setting the entry of the rule in {@code diagnostics.parameters}, or {@code null}
     * @return {@code true} if the rule is evaluated
     */
    private static boolean isEvaluated(String mode, JsonElement setting)
    {
        boolean disabled = setting != null && setting.isJsonPrimitive() && !setting.getAsBoolean();
        switch (mode)
        {
        case MODE_OFF:
            return false;
        case MODE_ALL:
            return true;
        case MODE_ONLY:
            return setting != null && !disabled;
        case MODE_EXCEPT:
            return setting == null;
        default:
            return !disabled;
        }
    }

    private static void applyLiveSettings(JsonObject root, JsonObject diagnostics)
    {
        // The trigger only controls what the server computes and publishes by itself. A pull request always waits
        // for the last change of the text and computes from it, so with "never" the answers are fresh and no
        // module is analysed twice, whether or not the server knows that this client pulls.
        diagnostics.addProperty("computeTrigger", "never"); //$NON-NLS-1$ //$NON-NLS-2$
        diagnostics.addProperty("analyzeOnStart", Boolean.FALSE); //$NON-NLS-1$
        // There is nobody to answer the question whether an error report may be sent.
        root.addProperty("sendErrors", "never"); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static Set<String> prefixed(Set<String> names)
    {
        Set<String> keys = new HashSet<>();
        names.forEach(name -> keys.add(RULE_PREFIX + name));
        return keys;
    }

    private static JsonObject object(JsonObject parent, String name)
    {
        JsonElement member = parent.get(name);
        if (member == null || member.isJsonNull())
        {
            parent.add(name, new JsonObject());
        }
        return parent.getAsJsonObject(name);
    }

    private static JsonArray array(JsonObject parent, String name)
    {
        JsonElement member = parent.get(name);
        return member != null && member.isJsonArray() ? member.getAsJsonArray() : new JsonArray();
    }

    private static String string(JsonObject parent, String name)
    {
        JsonElement member = parent.get(name);
        return member != null && member.isJsonPrimitive() ? member.getAsString() : EMPTY;
    }
}
