/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.localanalysis.DiagnosticsCatalog;

/** Tests for {@link CatalogRules}. */
public class CatalogRulesTest
{
    private static final List<DiagnosticsCatalog.Entry> FRESH =
        List.of(new DiagnosticsCatalog.Entry("Typo", "Typo", "new"));

    private final AtomicBoolean installed = new AtomicBoolean(true);

    private final AtomicInteger fetched = new AtomicInteger();

    private final AtomicInteger changed = new AtomicInteger();

    private Path folder;

    private CatalogRules rules;

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("catalog-rules-test");
        rules = new CatalogRules(folder, installed::get, _ ->
        {
            fetched.incrementAndGet();
            return FRESH;
        });
    }

    @After
    public void tearDown() throws IOException
    {
        try (Stream<Path> files = Files.walk(folder))
        {
            files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    @Test
    public void anOlderCatalogueServesUntilTheEngineWritesItAnew() throws IOException
    {
        keepOlderCatalogue();
        read(false);
        assertEquals("old", description());
        installed.set(false);
        read(true);
        assertEquals("old", description());
        assertEquals("the same texts are not told twice", 1, changed.get());
        assertEquals(0, fetched.get());

        installed.set(true);
        read(true);
        assertEquals("new", description());
        assertEquals(2, changed.get());
        assertEquals(1, fetched.get());
    }

    @Test
    public void aCurrentCatalogueIsNotFetched() throws IOException
    {
        DiagnosticsCatalog.save(folder.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME), FRESH);
        read(true);
        assertEquals("new", description());
        assertEquals(0, fetched.get());
    }

    @Test
    public void aMissingCatalogueIsFetched()
    {
        read(true);
        assertEquals("new", description());
        assertEquals(1, fetched.get());
    }

    /** The catalogue as the earlier versions wrote it, without a format. */
    private void keepOlderCatalogue() throws IOException
    {
        Files.writeString(folder.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME),
            "[{\"key\":\"Typo\",\"name\":\"Typo\",\"description\":\"old\"}]", StandardCharsets.UTF_8);
    }

    private void read(boolean engineWorks)
    {
        rules.read(engineWorks, new NullProgressMonitor(), changed::incrementAndGet);
    }

    private String description()
    {
        return rules.find("Typo").orElseThrow().description();
    }
}
