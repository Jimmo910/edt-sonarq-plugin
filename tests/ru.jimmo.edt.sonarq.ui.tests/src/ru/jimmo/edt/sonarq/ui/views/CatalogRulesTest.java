/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.localanalysis.DiagnosticsCatalog;

/** Tests for {@link CatalogRules}. */
public class CatalogRulesTest
{
    private static final List<DiagnosticsCatalog.Entry> FRESH =
        List.of(new DiagnosticsCatalog.Entry("Typo", "Typo", "new"));

    private static final Instant CHECKED = Instant.parse("2026-12-23T10:00:00Z");

    private final AtomicBoolean installed = new AtomicBoolean(true);

    private final AtomicInteger fetched = new AtomicInteger();

    private final AtomicInteger changed = new AtomicInteger();

    /** What the language server tells. */
    private List<DiagnosticsCatalog.Entry> answer = FRESH;

    /** What happens while the language server is being asked. */
    private Runnable meanwhile = () ->
    {
        // Nothing in most tests.
    };

    private Path folder;

    private CatalogRules rules;

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("catalog-rules-test");
        rules = new CatalogRules(folder, installed::get, _ ->
        {
            fetched.incrementAndGet();
            meanwhile.run();
            return answer;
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
        keepFreshCatalogue();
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

    /** The engine of the live analysis has not run yet, as in a new workspace. */
    @Test
    public void aCheckOfTheProjectBringsTheCatalogue() throws Exception
    {
        assertTrue("at the start there is none", load(false, null));
        assertEquals(Optional.empty(), rules.find("Typo"));

        keepFreshCatalogue();
        assertFalse("nothing has happened", load(false, null));
        assertTrue(load(false, CHECKED));
        assertEquals("new", description());
        assertEquals(1, changed.get());
        assertEquals("nobody has to be asked", 0, fetched.get());
        assertFalse("all is known", load(true, CHECKED.plusSeconds(60)));
    }

    @Test
    public void nothingIsReadTwiceInVain() throws Exception
    {
        assertTrue(load(false, null));
        assertTrue(load(false, CHECKED));
        assertFalse("the same check", load(false, CHECKED));
        assertTrue("the next check", load(false, CHECKED.plusSeconds(60)));
        assertFalse("an earlier one, of another project", load(false, CHECKED));

        installed.set(false);
        assertTrue("an engine of the user", load(true, CHECKED));
        assertFalse(load(true, CHECKED));
        assertEquals(0, fetched.get());
    }

    @Test
    public void anEngineThatTellsNothingIsAskedOnce() throws Exception
    {
        answer = List.of();
        assertTrue(load(true, null));
        assertFalse(load(true, null));
        assertFalse(load(false, null));
        assertFalse("another start of the engine", load(true, null));

        keepFreshCatalogue();
        assertTrue("a check may still bring it", load(true, CHECKED));
        assertEquals("new", description());
        assertEquals(1, fetched.get());
    }

    /** Nothing else has to happen in the view to see what the check has brought. */
    @Test
    public void aCheckThatEndsDuringAReadingIsNotMissed() throws Exception
    {
        answer = List.of();
        meanwhile = () ->
        {
            try
            {
                keepFreshCatalogue();
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
            assertNull("the job runs already", rules.load(true, CHECKED, changed::incrementAndGet));
        };
        assertTrue(load(true, null));
        assertEquals("new", description());
        assertEquals(1, changed.get());
        assertEquals(1, fetched.get());
    }

    /** Tells whether there was something to do, and waits for it. */
    private boolean load(boolean engineWorks, Instant checkedAt) throws InterruptedException
    {
        Job job = rules.load(engineWorks, checkedAt, changed::incrementAndGet);
        if (job != null)
        {
            job.join();
        }
        return job != null;
    }

    private void keepFreshCatalogue() throws IOException
    {
        DiagnosticsCatalog.save(folder.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME), FRESH);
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
