/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.localanalysis.LocalIssueProvider;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.model.TextRange;
import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;

/** Tests for {@link CheckStore}. */
public class CheckStoreTest
{
    private static final CheckConditions CONDITIONS = new CheckConditions("1.0", "[Typo], [Продажи]");

    private static final Path PROJECT = Path.of("project");

    private static final Instant TIME = Instant.parse("2026-12-22T17:12:00.123456789Z");

    private static final long LIMIT = 1 << 20;

    private Path folder;

    private CheckStore store;

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("sonarq-checks");
        store = new CheckStore(folder, 3, LIMIT, LIMIT);
    }

    @After
    public void tearDown()
    {
        TempDirectories.delete(folder);
    }

    private static StoredCheck check(GitHead head, int issues)
    {
        SonarIssue issue = new SonarIssue("k", "bsl:Typo", SonarSeverity.MINOR, SonarIssueType.BUG, "p:src/A.bsl",
            "Опечатка \"а\"", 3).withLocation(new TextRange(3, 1, 3, 5), "hash");
        return new StoredCheck(CONDITIONS, head, TIME,
            List.of(new ModuleStamps.StoredModule("src/A.bsl", 5_000_000_000L, 1_766_000_000_123L, "abc")),
            List.of("src/A.bsl"), new ServerIssues("whole check", "check " + TIME, null,
                Collections.nCopies(issues, issue), Completeness.TRUNCATED, Completeness.COMPLETE, Map.of(), 20_000,
                TIME));
    }

    private Path file() throws IOException
    {
        try (Stream<Path> files = Files.list(folder))
        {
            return files.findFirst().orElseThrow();
        }
    }

    private Optional<StoredCheck> read(CheckStore from)
    {
        return from.read("p", PROJECT, CONDITIONS);
    }

    @Test
    public void givesBackWhatWasWritten() throws IOException
    {
        for (GitHead head : Arrays.asList(new GitHead("feature", "123"), new GitHead(null, "123"), GitHead.NONE, null))
        {
            StoredCheck check = check(head, 2);
            store.write("p", PROJECT, check);
            assertEquals(Optional.of(check), read(store));
        }
        store.delete("p");
        assertEquals(Optional.empty(), read(store));
        store.delete("p");
    }

    @Test
    public void aCheckOfSomethingElseIsNotGiven() throws IOException
    {
        store.write("p", PROJECT, check(GitHead.NONE, 1));
        assertEquals(Optional.empty(), store.read("q", PROJECT, CONDITIONS));
        assertEquals(Optional.empty(), store.read("p", Path.of("other"), CONDITIONS));
        assertEquals(Optional.empty(),
            store.read("p", PROJECT, new CheckConditions("1.1", CONDITIONS.rules())));
        assertEquals(Optional.empty(), store.read("p", PROJECT, new CheckConditions("1.0", "")));
    }

    @Test
    public void aDamagedFileIsIgnored() throws IOException
    {
        store.write("p", PROJECT, check(GitHead.NONE, 5));
        byte[] whole = Files.readAllBytes(file());
        for (int length = 0; length < whole.length; length += 7)
        {
            Files.write(file(), Arrays.copyOf(whole, length));
            assertEquals("the first bytes: " + length, Optional.empty(), read(store));
        }
        byte[] changed = whole.clone();
        // The checksum.
        changed[changed.length - 6] ^= 1;
        Files.write(file(), changed);
        assertEquals(Optional.empty(), read(store));
        Files.write(file(), whole);
        assertTrue(read(store).isPresent());
    }

    /** A check takes long, so an update of the plug-in does not throw it away. */
    @Test
    public void aFileOfTheEarlierVersionIsRead() throws IOException
    {
        StoredCheck check = check(GitHead.NONE, 2);
        store.write("p", PROJECT, check);
        replace("\"leftOut\":null,", "");
        assertEquals(Optional.empty(), read(store));
        replace("\"format\":2", "\"format\":1");
        assertEquals(Optional.of(check), read(store));
    }

    /** As many issues and modules as a very large configuration has, with long names, in the limits of the store. */
    @Test
    public void theLargestCheckIsKept() throws IOException
    {
        List<ModuleStamps.StoredModule> modules = new ArrayList<>();
        for (int i = 0; i < 15_000; i++)
        {
            String hash = String.format("%040x", BigInteger.valueOf(i * 2_654_435_761L).pow(4));
            modules.add(new ModuleStamps.StoredModule(moduleOf(i), 40_000 + i, 1_766_000_000_123L + i, hash));
        }
        List<SonarIssue> issues = new ArrayList<>();
        for (int i = 0; i < LocalIssueProvider.MAX_ISSUES; i++)
        {
            String path = moduleOf(i % modules.size());
            issues.add(new SonarIssue("CognitiveComplexity:" + path + ':' + i + ":5", "bsl:CognitiveComplexity",
                SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL, "p:" + path,
                "Когнитивная сложность метода \"ПриСозданииНаСервереПродолжение" + i
                    + "\" равна 24, а допустимо не больше 15. Разделите метод на несколько методов поменьше",
                i));
        }
        StoredCheck check = new StoredCheck(CONDITIONS, GitHead.NONE, TIME, modules, List.of(),
            new ServerIssues("whole check", "check " + TIME, null, issues, Completeness.TRUNCATED,
                Completeness.COMPLETE, Map.of(), 800_000, TIME,
                Map.of(SonarSeverity.MAJOR, 50_000, SonarSeverity.INFO, 700_000)));
        CheckStore real = new CheckStore(folder);

        real.write("p", PROJECT, check);

        assertEquals(Optional.of(check), read(real));
    }

    private static String moduleOf(int number)
    {
        return "src/Documents/РеализацияТоваровИУслугСПродолжением" + number
            + "/Forms/ФормаДокументаДляОтветственногоИсполнителя/Module.bsl";
    }

    private void replace(String old, String text) throws IOException
    {
        String json;
        try (InputStream input = new GZIPInputStream(Files.newInputStream(file())))
        {
            json = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(json, json.contains(old));
        try (OutputStream output = new GZIPOutputStream(Files.newOutputStream(file())))
        {
            output.write(json.replace(old, text).getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    public void aFileOfAnotherVersionOrWithWrongValuesIsIgnored() throws IOException
    {
        for (List<String> change : List.of(List.of("\"format\":2", "\"format\":3"), List.of("MINOR", "UNHEARD"),
            List.of("\"abc\"", "null"), List.of("\"kept\"", "\"lost\""), List.of("20000", "\"many\"")))
        {
            store.write("p", PROJECT, check(GitHead.NONE, 1));
            assertTrue(read(store).isPresent());
            replace(change.get(0), change.get(1));
            assertEquals(change.toString(), Optional.empty(), read(store));
        }
    }

    @Test
    public void aFileThatIsTooBigIsIgnored() throws IOException
    {
        store.write("p", PROJECT, check(GitHead.NONE, 100));
        long size = Files.size(file());
        assertTrue(read(new CheckStore(folder, 3, size, LIMIT)).isPresent());
        assertEquals("packed", Optional.empty(), read(new CheckStore(folder, 3, size - 1, LIMIT)));
        assertEquals("unpacked", Optional.empty(), read(new CheckStore(folder, 3, size, size)));
    }

    @Test
    public void aCheckThatIsTooBigLeavesTheEarlierOne() throws IOException
    {
        StoredCheck earlier = check(GitHead.NONE, 1);
        store.write("p", PROJECT, earlier);
        StoredCheck big = check(GitHead.NONE, LocalIssueProvider.MAX_ISSUES + 1);
        assertThrows(IOException.class, () -> store.write("p", PROJECT, big));
        CheckStore small = new CheckStore(folder, 3, 10, LIMIT);
        assertThrows(IOException.class, () -> small.write("p", PROJECT, earlier));
        assertEquals(Optional.of(earlier), read(store));
        try (Stream<Path> files = Files.list(folder))
        {
            assertEquals("nothing else is left", 1, files.count());
        }
    }

    /** Such a file would be refused later, and the earlier one would be lost. */
    @Test
    public void aCheckThatWouldUnpackToTooMuchLeavesTheEarlierOne() throws IOException
    {
        StoredCheck earlier = check(GitHead.NONE, 1);
        CheckStore small = new CheckStore(folder, 3, LIMIT, 2_000);
        small.write("p", PROJECT, earlier);
        assertThrows(IOException.class, () -> small.write("p", PROJECT, check(GitHead.NONE, 1_000)));
        assertEquals(Optional.of(earlier), read(small));
    }

    @Test
    public void aProjectHasOneLane()
    {
        Executor pool = Runnable::run;
        assertSame(store.laneOf("p", pool), store.laneOf("p", pool));
        assertNotSame(store.laneOf("p", pool), store.laneOf("q", pool));
    }

    @Test
    public void theOldestFilesAreDeleted() throws IOException
    {
        StoredCheck check = check(GitHead.NONE, 1);
        store.write("p", PROJECT, check);
        Files.setLastModifiedTime(file(), FileTime.fromMillis(1_000));
        store.write("q", PROJECT, check);
        store.write("r", PROJECT, check);
        assertTrue(read(store).isPresent());
        store.write("s", PROJECT, check);
        assertEquals(Optional.empty(), read(store));
        for (String left : List.of("q", "r", "s"))
        {
            assertTrue(left, store.read(left, PROJECT, CONDITIONS).isPresent());
        }
    }
}
