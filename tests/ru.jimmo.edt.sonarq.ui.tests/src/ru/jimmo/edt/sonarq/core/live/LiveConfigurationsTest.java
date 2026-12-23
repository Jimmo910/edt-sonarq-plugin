/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Tests {@link LiveConfigurations}. */
public class LiveConfigurationsTest
{
    private static final String PREFIX = "bsl-language-server:";

    private static final String FIRST_PAGE = """
        {"total": 6, "p": 1, "ps": 4, "rules": [
          {"key": "bsl-language-server:LineLength", "severity": "MINOR", "params": [
            {"key": "maxLineLength", "defaultValue": "120", "type": "INTEGER"},
            {"key": "checkMethodDescription", "defaultValue": "true", "type": "BOOLEAN"},
            {"key": "broken", "defaultValue": "1", "type": "INTEGER"}]},
          {"key": "bsl-language-server:CommentedCode", "severity": "MINOR", "params": [
            {"key": "threshold", "defaultValue": "0.9", "type": "FLOAT"}]},
          {"key": "bsl-language-server:UsingHardcodeSecretInformation", "severity": "CRITICAL", "params": [
            {"key": "searchWords", "defaultValue": "Пароль|Password", "type": "STRING"}]},
          {"key": "bsl-language-server:MissingCommonModuleMethod", "severity": "BLOCKER", "params": []}],
         "actives": {
          "bsl-language-server:LineLength": [
            {"qProfile": "other", "severity": "INFO", "params": [{"key": "maxLineLength", "value": "80"}]},
            {"qProfile": "main", "severity": "MAJOR", "params": [
              {"key": "maxLineLength", "value": "150"},
              {"key": "checkMethodDescription", "value": "false"},
              {"key": "broken", "value": "many"},
              {"key": "undescribed", "value": "1"}]}],
          "bsl-language-server:CommentedCode": [
            {"qProfile": "main", "severity": "MINOR", "params": [{"key": "threshold", "value": "0.75"}]}],
          "bsl-language-server:UsingHardcodeSecretInformation": [
            {"qProfile": "main", "severity": "CRITICAL", "params": [{"key": "searchWords", "value": "15"}]}],
          "bsl-language-server:MissingCommonModuleMethod": [
            {"qProfile": "main", "severity": "BLOCKER", "params": []}]}}
        """;

    private static final String SECOND_PAGE = """
        {"total": 6, "p": 2, "ps": 4, "rules": [
          {"key": "bsl-language-server:EmptyCodeBlock", "severity": "MAJOR", "params": []},
          {"key": "edt-rules:some-check", "severity": "INFO", "params": []}],
         "actives": {
          "bsl-language-server:EmptyCodeBlock": [{"qProfile": "main", "severity": "INFO", "params": []}],
          "edt-rules:some-check": [{"qProfile": "main", "severity": "INFO", "params": []}]}}
        """;

    private static LiveConfiguration convert()
    {
        return LiveConfigurations.fromProfile(List.of(FIRST_PAGE, SECOND_PAGE), "main", "ru");
    }

    private static JsonObject diagnostics(LiveConfiguration configuration)
    {
        return JsonParser.parseString(configuration.json()).getAsJsonObject().getAsJsonObject("diagnostics");
    }

    @Test
    public void convertsActiveRulesWithTypedParameters()
    {
        LiveConfiguration configuration = convert();
        JsonObject expected = JsonParser.parseString("""
            {"language": "ru", "sendErrors": "never", "diagnostics": {
              "mode": "only", "computeTrigger": "never", "analyzeOnStart": false, "parameters": {
                "LineLength": {"maxLineLength": 150, "checkMethodDescription": false},
                "CommentedCode": {"threshold": 0.75},
                "UsingHardcodeSecretInformation": {"searchWords": "15"},
                "EmptyCodeBlock": true,
                "ParseError": true}}}
            """).getAsJsonObject();
        assertEquals(expected, JsonParser.parseString(configuration.json()));
    }

    @Test
    public void describesTheRules()
    {
        LiveConfiguration configuration = convert();
        assertEquals(Set.of(PREFIX + "LineLength", PREFIX + "CommentedCode",
            PREFIX + "UsingHardcodeSecretInformation", PREFIX + "EmptyCodeBlock"), configuration.evaluatedRules());
        assertEquals(Set.of(PREFIX + "MissingCommonModuleMethod", "edt-rules:some-check"),
            configuration.notEvaluatedRules());
        assertEquals("the severity of the profile, not of the rule", SonarSeverity.MAJOR,
            configuration.severities().get(PREFIX + "LineLength"));
        assertTrue("evaluated for the status only", configuration.hiddenRules().contains(PREFIX + "ParseError"));
    }

    @Test
    public void fingerprintFollowsTheContent()
    {
        String fingerprint = convert().fingerprint();
        assertEquals("the order of pages does not matter", fingerprint, LiveConfigurations
            .fromProfile(List.of(SECOND_PAGE, FIRST_PAGE), "main", "ru").fingerprint());
        assertNotEquals(fingerprint, LiveConfigurations
            .fromProfile(List.of(FIRST_PAGE.replace("150", "151"), SECOND_PAGE), "main", "ru").fingerprint());
        assertNotEquals(fingerprint,
            LiveConfigurations.fromProfile(List.of(FIRST_PAGE, SECOND_PAGE), "main", "en").fingerprint());
    }

    @Test
    public void refusesIncompleteOrMalformedAnswers()
    {
        assertThrows(JsonParseException.class,
            () -> LiveConfigurations.fromProfile(List.of(FIRST_PAGE), "main", "ru"));
        assertThrows(JsonParseException.class,
            () -> LiveConfigurations.fromProfile(List.of("{\"errors\":[]}"), "main", "ru"));
        assertThrows(JsonParseException.class,
            () -> LiveConfigurations.fromProfile(List.of("<html>"), "main", "ru"));
    }

    @Test
    public void usesDisabledDiagnosticsWithoutServer()
    {
        LiveConfiguration configuration =
            LiveConfigurations.fromLocalSettings(Set.of("LineLength", "ParseError"), null, "en");
        JsonObject parameters = diagnostics(configuration).getAsJsonObject("parameters");
        assertEquals("{\"LineLength\":false,\"MissingCommonModuleMethod\":false,"
            + "\"MissingEventSubscriptionHandler\":false,\"QueryToMissingMetadata\":false,"
            + "\"ScheduledJobHandler\":false,\"UnknownMember\":false,\"UnsafeFindByCode\":false,"
            + "\"WrongHttpServiceHandler\":false,\"WrongWebServiceHandler\":false}", parameters.toString());
        for (String rule : LiveConfigurations.ALWAYS_OFF)
        {
            assertFalse(rule + " would be wrong", configuration.evaluatedRules()
                .contains(PREFIX + rule));
        }
        assertFalse(configuration.evaluatedRules().contains(PREFIX + "LineLength"));
        assertTrue(configuration.evaluatedRules().contains(PREFIX + "EmptyCodeBlock"));
        assertTrue("switched off, but needed for the status",
            configuration.hiddenRules().contains(PREFIX + "ParseError"));
    }

    @Test
    public void projectFileHasPriority()
    {
        LiveConfiguration configuration = LiveConfigurations.fromLocalSettings(Set.of("EmptyCodeBlock"), """
            {"language": "en", "configurationRoot": "src", "traceLog": "log.txt", "diagnostics": {
              "mode": "only", "computeTrigger": "onSave", "parameters": {
                "EmptyCodeBlock": {"commentAsCode": true}, "LineLength": false}}}
            """, "ru");
        JsonObject root = JsonParser.parseString(configuration.json()).getAsJsonObject();
        assertEquals("en", root.get("language").getAsString());
        assertFalse(root.has("configurationRoot"));
        assertFalse(root.has("traceLog"));
        JsonObject diagnostics = diagnostics(configuration);
        assertEquals("never", diagnostics.get("computeTrigger").getAsString());
        assertTrue(diagnostics.getAsJsonObject("parameters").get("ParseError").getAsBoolean());
        assertTrue(diagnostics.getAsJsonObject("parameters").getAsJsonObject("EmptyCodeBlock").get("commentAsCode")
            .getAsBoolean());
        assertEquals(Set.of(PREFIX + "EmptyCodeBlock"), configuration.evaluatedRules());

        assertThrows(JsonParseException.class,
            () -> LiveConfigurations.fromLocalSettings(Set.of(), "{\"diagnostics\": []}", "ru"));
    }

    @Test
    public void writesFileOfItsOwnForEveryFingerprint() throws IOException
    {
        Path folder = Files.createTempDirectory("sonarq-live-configuration");
        try
        {
            LiveConfiguration configuration = convert();
            Path file = configuration.write(folder);
            assertEquals(folder.resolve(configuration.fingerprint()).resolve(".bsl-language-server.json"), file);
            assertEquals(configuration.json(), Files.readString(file));
            assertEquals(file, configuration.write(folder));
        }
        finally
        {
            TempDirectories.delete(folder);
        }
    }
}
