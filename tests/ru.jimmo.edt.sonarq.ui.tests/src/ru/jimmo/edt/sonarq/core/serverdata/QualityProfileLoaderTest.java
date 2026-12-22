/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.core.live.LiveConfigurations;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Tests for {@link QualityProfileLoader}. */
public class QualityProfileLoaderTest
{
    private static final String RULES = "/api/rules/search";

    private static final String RULE = LiveConfigurations.RULE_PREFIX + "Typo";

    private StubProject project;

    private Path folder;

    private QualityProfileLoader loader;

    private volatile String updated = "2026-01-01";

    private volatile int total = 3;

    @Before
    public void setUp() throws IOException
    {
        project = new StubProject();
        folder = Files.createTempDirectory("sonarq-profile-test");
        loader = newLoader();
        project.server.on("/api/qualityprofiles/search", exchange -> StubSonarServer.answer(exchange, 200,
            "{\"profiles\":[{\"key\":\"P1\",\"name\":\"Trade\",\"rulesUpdatedAt\":\"" + updated + "\"}]}"));
        project.server.on(RULES,
            exchange -> StubSonarServer.answer(exchange, 200, page(StubProject.query(exchange).get("p"))));
    }

    @After
    public void tearDown()
    {
        project.close();
        TempDirectories.delete(folder);
    }

    private QualityProfileLoader newLoader()
    {
        return new QualityProfileLoader(project.client, new ServerDataCache(folder, project.server.url()));
    }

    /** Two rules on the first page and one on the second. */
    private String page(String number)
    {
        String rules = switch (number)
        {
            case "1" -> "{\"key\":\"" + RULE + "\"},{\"key\":\"bsl:B\"}";
            case "2" -> "{\"key\":\"bsl:C\"}";
            default -> "";
        };
        String actives = "1".equals(number)
            ? "\"" + RULE + "\":[{\"qProfile\":\"P1\",\"severity\":\"MINOR\",\"params\":[]}]" : "";
        return "{\"total\":" + total + ",\"p\":" + number + ",\"rules\":[" + rules + "],\"actives\":{" + actives
            + "}}";
    }

    private Optional<QualityProfile> load() throws SonarServerException
    {
        return loader.load(StubProject.KEY, new NullProgressMonitor());
    }

    @Test
    public void readsAllPagesAsTheyAre() throws Exception
    {
        assertEquals(Optional.of(new QualityProfile("P1", "Trade", "2026-01-01", List.of(page("1"), page("2")))),
            load());
    }

    @Test
    public void theLiveEngineUnderstandsThePages() throws Exception
    {
        QualityProfile profile = load().orElseThrow();
        assertEquals(Map.of(RULE, SonarSeverity.MINOR),
            LiveConfigurations.fromProfile(profile.pages(), profile.key(), "ru").severities());
    }

    @Test
    public void rulesAreReadAgainOnlyWhenTheyChanged() throws Exception
    {
        QualityProfile first = load().orElseThrow();
        assertEquals(Optional.of(first), load());
        assertEquals(2, project.requests(RULES));
        updated = "2026-02-02";
        assertEquals("2026-02-02", load().orElseThrow().rulesUpdatedAt());
        assertEquals(4, project.requests(RULES));
    }

    @Test
    public void theProfileCanBeReadBackWithoutTheServer() throws Exception
    {
        assertEquals(Optional.empty(), loader.cached(StubProject.KEY));
        Optional<QualityProfile> loaded = load();
        assertEquals(loaded, newLoader().cached(StubProject.KEY));
        assertEquals(Optional.empty(), newLoader().cached("other"));
    }

    @Test
    public void aListThatEndsTooEarlyIsAFailure()
    {
        total = 5;
        assertThrows(SonarServerException.class, this::load);
        assertEquals(Optional.empty(), loader.cached(StubProject.KEY));
    }
}
