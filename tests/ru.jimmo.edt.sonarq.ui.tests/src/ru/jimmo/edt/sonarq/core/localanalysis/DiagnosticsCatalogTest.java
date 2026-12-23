/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.SonarRule;

/** Tests for {@link DiagnosticsCatalog}. */
public class DiagnosticsCatalogTest
{
    private Path tempDir;

    @After
    public void tearDown() throws IOException
    {
        if (tempDir == null)
        {
            return;
        }
        try (var walk = Files.walk(tempDir))
        {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    @Test
    public void fromReportBuildsSortedEntriesFromRules()
    {
        Map<String, SonarRule> rules = new LinkedHashMap<>();
        rules.put("Typo", new SonarRule("Typo", "Typo rule", ""));
        rules.put("MethodSize", new SonarRule("MethodSize", "Method size", "<p>Methods should be short.</p>"));
        SarifReport report = new SarifReport(List.of(), rules);

        List<DiagnosticsCatalog.Entry> entries = DiagnosticsCatalog.fromReport(report);

        assertEquals(2, entries.size());
        assertEquals("MethodSize", entries.get(0).key());
        assertEquals("Method size", entries.get(0).name());
        assertEquals("Methods should be short.", entries.get(0).description());
        assertEquals("Typo", entries.get(1).key());
        assertEquals("Typo rule", entries.get(1).name());
        assertEquals("", entries.get(1).description());
    }

    @Test
    public void fromReportOnEmptyRulesYieldsEmptyList()
    {
        SarifReport report = new SarifReport(List.of(), Map.of());

        assertTrue(DiagnosticsCatalog.fromReport(report).isEmpty());
    }

    @Test
    public void saveThenLoadRoundTripsEntries() throws IOException
    {
        tempDir = Files.createTempDirectory("diagnostics-catalog-test");
        Path file = tempDir.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME);
        List<DiagnosticsCatalog.Entry> original = List.of(
            new DiagnosticsCatalog.Entry("MethodSize", "Method size", "Methods should be short."),
            new DiagnosticsCatalog.Entry("Typo", "Typo rule", ""));

        DiagnosticsCatalog.save(file, original);
        List<DiagnosticsCatalog.Entry> loaded = DiagnosticsCatalog.load(file);

        assertEquals(original, loaded);
    }

    @Test
    public void loadOfOldFormatFileWithoutDescriptionMemberYieldsEmptyDescription() throws IOException
    {
        tempDir = Files.createTempDirectory("diagnostics-catalog-test");
        Path file = tempDir.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME);
        Files.writeString(file, "[{\"key\":\"MethodSize\",\"name\":\"Method size\"}]", StandardCharsets.UTF_8);

        List<DiagnosticsCatalog.Entry> loaded = DiagnosticsCatalog.load(file);

        assertEquals(1, loaded.size());
        assertEquals("MethodSize", loaded.get(0).key());
        assertEquals("Method size", loaded.get(0).name());
        assertEquals("", loaded.get(0).description());
    }

    @Test
    public void onlyACatalogueWrittenByThisVersionIsCurrent() throws IOException
    {
        tempDir = Files.createTempDirectory("diagnostics-catalog-test");
        Path file = tempDir.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME);
        assertFalse("there is no file", DiagnosticsCatalog.isCurrent(file));

        DiagnosticsCatalog.save(file, List.of(new DiagnosticsCatalog.Entry("Typo", "Typo rule", "")));
        assertTrue(DiagnosticsCatalog.isCurrent(file));

        Files.writeString(file, "[{\"key\":\"Typo\",\"name\":\"Typo rule\",\"description\":\"\"}]",
            StandardCharsets.UTF_8);
        assertFalse(DiagnosticsCatalog.isCurrent(file));
        assertEquals("an older one is still read", 1, DiagnosticsCatalog.load(file).size());
    }

    @Test
    public void aNameHasNoMarkdownMarks() throws IOException
    {
        tempDir = Files.createTempDirectory("diagnostics-catalog-test");
        Path file = tempDir.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME);
        Files.writeString(file, "[{\"key\":\"Typo\",\"name\":\"Spaces around `+ - * /`\",\"description\":\"\"}]",
            StandardCharsets.UTF_8);

        assertEquals("a kept catalogue too", "Spaces around + - * /", DiagnosticsCatalog.load(file).get(0).name());
    }

    @Test
    public void loadOfMissingFileYieldsEmptyList()
    {
        Path missing = Path.of("this-file-does-not-exist-" + System.nanoTime() + ".json");

        assertTrue(DiagnosticsCatalog.load(missing).isEmpty());
    }

    @Test
    public void loadOfCorruptFileYieldsEmptyList() throws IOException
    {
        tempDir = Files.createTempDirectory("diagnostics-catalog-test");
        Path file = tempDir.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME);
        Files.writeString(file, "{ not valid json array", StandardCharsets.UTF_8);

        assertTrue(DiagnosticsCatalog.load(file).isEmpty());
    }

    @Test
    public void catalogFileNameConstantIsExpected()
    {
        assertEquals("bsl-diagnostics-catalog.json", DiagnosticsCatalog.CATALOG_FILE_NAME);
    }
}
