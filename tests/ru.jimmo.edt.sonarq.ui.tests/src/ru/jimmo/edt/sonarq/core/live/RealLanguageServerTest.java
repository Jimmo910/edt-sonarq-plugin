/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/**
 * Runs a real BSL Language Server on a small generated configuration. Skipped unless the system property
 * {@code sonarq.bslLanguageServer} or the environment variable {@code SONARQ_BSL_LANGUAGE_SERVER} names its
 * launcher or its executable {@code .jar}.
 */
public class RealLanguageServerTest
{
    private static final String MODULE = "CommonModules/ОбщийМодуль/Module.bsl";
    private static final String FORM_MODULE = "Catalogs/Товары/Forms/ФормаЭлемента/Module.bsl";
    private static final String STATEMENTS = "bsl-language-server:OneStatementPerLine";

    private static final String PROFILE = """
        {"total": 1, "rules": [{"key": "bsl-language-server:OneStatementPerLine", "params": []}],
         "actives": {"bsl-language-server:OneStatementPerLine": [
           {"qProfile": "main", "severity": "BLOCKER", "params": []}]}}
        """;

    private static final String OLD_TEXT = """
        Процедура Проверка() Экспорт
        \tПервая = 1;
        КонецПроцедуры
        """;

    private static final String KIND_PROFILE = """
        {"total": 3, "rules": [{"key": "bsl-language-server:UnusedLocalVariable", "params": []},
           {"key": "bsl-language-server:UnusedLocalMethod", "params": []},
           {"key": "bsl-language-server:CodeOutOfRegion", "params": []}],
         "actives": {
           "bsl-language-server:UnusedLocalVariable": [{"qProfile": "main", "severity": "MAJOR", "params": []}],
           "bsl-language-server:UnusedLocalMethod": [{"qProfile": "main", "severity": "MAJOR", "params": []}],
           "bsl-language-server:CodeOutOfRegion": [{"qProfile": "main", "severity": "INFO", "params": []}]}}
        """;

    private static final String FORM_TEXT = """
        &НаСервере
        Процедура ПриСозданииНаСервере(Отказ, СтандартнаяОбработка)
        \tЦена = 1;
        КонецПроцедуры
        """;

    private static String location()
    {
        String property = System.getProperty("sonarq.bslLanguageServer");
        return property != null ? property : System.getenv("SONARQ_BSL_LANGUAGE_SERVER");
    }

    private static void write(Path file, String content) throws IOException
    {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static void createSources(Path source) throws IOException
    {
        write(source.resolve("Configuration/Configuration.mdo"), """
            <?xml version="1.0" encoding="UTF-8"?>
            <mdclass:Configuration xmlns:mdclass="http://g5.1c.ru/v8/dt/metadata/mdclass" \
            uuid="0a3f4c52-6d3c-4b1e-9a52-3f1b7c1d2e01">
              <name>Проба</name>
              <scriptVariant>Russian</scriptVariant>
              <compatibilityMode>8.3.24</compatibilityMode>
              <commonModules>CommonModule.ОбщийМодуль</commonModules>
              <catalogs>Catalog.Товары</catalogs>
            </mdclass:Configuration>
            """);
        write(source.resolve("CommonModules/ОбщийМодуль/ОбщийМодуль.mdo"), """
            <?xml version="1.0" encoding="UTF-8"?>
            <mdclass:CommonModule xmlns:mdclass="http://g5.1c.ru/v8/dt/metadata/mdclass" \
            uuid="0a3f4c52-6d3c-4b1e-9a52-3f1b7c1d2e02">
              <name>ОбщийМодуль</name>
              <server>true</server>
            </mdclass:CommonModule>
            """);
        write(source.resolve(MODULE), OLD_TEXT);
        write(source.resolve("Catalogs/Товары/Товары.mdo"), """
            <?xml version="1.0" encoding="UTF-8"?>
            <mdclass:Catalog xmlns:mdclass="http://g5.1c.ru/v8/dt/metadata/mdclass" \
            uuid="0a3f4c52-6d3c-4b1e-9a52-3f1b7c1d2e03">
              <name>Товары</name>
              <forms uuid="0a3f4c52-6d3c-4b1e-9a52-3f1b7c1d2e04">
                <name>ФормаЭлемента</name>
              </forms>
            </mdclass:Catalog>
            """);
        write(source.resolve(FORM_MODULE), FORM_TEXT);
    }

    private static Set<String> rules(LiveResult result)
    {
        return result.diagnostics().stream().map(LiveDiagnostic::ruleKey).collect(Collectors.toSet());
    }

    @Test(timeout = 600_000L)
    public void analysesModuleOfSmallConfiguration() throws Exception
    {
        run(PROFILE, engine ->
        {
            String newText = OLD_TEXT.replace("Первая = 1;", "Первая = 1; Вторая = 2;");
            LivePairResult pair = engine.analyzePair(MODULE, OLD_TEXT, newText).get(9, TimeUnit.MINUTES);

            assertTrue(pair.toString(), pair.complete());
            assertFalse(pair.after().engineVersion().isEmpty());
            // Any other rule here would mean that the server has not taken the generated configuration.
            assertEquals(Set.of(), rules(pair.before()));
            assertEquals(Set.of(STATEMENTS), rules(pair.after()));
            LiveDiagnostic finding = pair.after().diagnostics().get(0);
            assertEquals(SonarSeverity.BLOCKER, finding.severity());
            assertEquals(1, finding.range().startLine());

            LiveResult broken = engine.analyze(MODULE, "Процедура (").get(2, TimeUnit.MINUTES);
            assertEquals(LiveResult.Status.PARSE_ERROR, broken.status());
            engine.stop(Duration.ofSeconds(10));
            assertEquals(LiveEngineState.STOPPED, engine.state());
        });
    }

    /** The server takes the kind of a module from the metadata. These rules depend on it. */
    @Test(timeout = 600_000L)
    public void knowsTheModuleOfAForm() throws Exception
    {
        run(KIND_PROFILE, engine ->
        {
            LiveResult common = engine.analyze(MODULE, FORM_TEXT).get(9, TimeUnit.MINUTES);
            assertEquals("the rules work", Set.of("bsl-language-server:UnusedLocalVariable",
                "bsl-language-server:UnusedLocalMethod", "bsl-language-server:CodeOutOfRegion"), rules(common));

            String withHandler = FORM_TEXT + """

                &НаКлиенте
                Процедура ПриОткрытии(Отказ)
                \tСумма = 1;
                КонецПроцедуры
                """;
            LivePairResult form =
                engine.analyzePair(FORM_MODULE, FORM_TEXT, withHandler).get(2, TimeUnit.MINUTES);
            assertTrue(form.toString(), form.complete());
            assertEquals(Set.of("bsl-language-server:CodeOutOfRegion"), rules(form.before()));
            assertEquals(Set.of("bsl-language-server:CodeOutOfRegion"), rules(form.after()));
        });
    }

    private static void run(String profile, Check check) throws Exception
    {
        String location = location();
        assumeTrue("no language server is given", location != null && !location.isBlank());
        Path folder = Files.createTempDirectory("sonarq-real-server").toRealPath();
        List<String> command =
            location.endsWith(".jar") ? List.of(FakeServer.java(), "-jar", location) : List.of(location);
        try
        {
            createSources(folder.resolve("src"));
            MirrorWorkspace mirror = new MirrorWorkspace(folder.resolve("src"), folder.resolve("mirror"));
            mirror.refresh(() -> false);
            LiveConfiguration configuration = LiveConfigurations.fromProfile(List.of(profile), "main", "ru");
            LiveEngineSettings settings = new LiveEngineSettings(command, mirror.root(), configuration,
                configuration.write(folder.resolve("configuration")), LiveEngineSettings.DEFAULT_MAX_HEAP_MB,
                LiveTimings.DEFAULT);
            try (LiveEngine engine = new LiveEngine(settings))
            {
                engine.start();
                check.run(engine);
            }
        }
        finally
        {
            TempDirectories.delete(folder);
        }
    }

    /** What a test does with a started server. */
    @FunctionalInterface
    private interface Check
    {
        void run(LiveEngine engine) throws Exception;
    }
}
