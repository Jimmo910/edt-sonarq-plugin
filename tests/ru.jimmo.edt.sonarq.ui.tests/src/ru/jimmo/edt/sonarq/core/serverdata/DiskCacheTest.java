/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;

/** Tests for {@link DiskCache}. */
public class DiskCacheTest
{
    private Path folder;

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("sonarq-cache-test");
    }

    @After
    public void tearDown()
    {
        TempDirectories.delete(folder);
    }

    /** Random bytes do not compress, so an entry takes a little more than its length. */
    private static byte[] bytes(int length)
    {
        byte[] bytes = new byte[length];
        new Random(length).nextBytes(bytes);
        return bytes;
    }

    private List<Path> files() throws IOException
    {
        try (Stream<Path> files = Files.list(folder))
        {
            return files.toList();
        }
    }

    /** Makes the files there look older than those written later. */
    private void age(long seconds) throws IOException
    {
        for (Path file : files())
        {
            FileTime time = Files.getLastModifiedTime(file);
            Files.setLastModifiedTime(file, FileTime.fromMillis(time.toMillis() - seconds * 1000));
        }
    }

    @Test
    public void keepsAndReplacesEntries()
    {
        DiskCache cache = new DiskCache(folder.resolve("new"), 1_000_000);
        assertTrue(cache.get("a").isEmpty());
        cache.put("a", bytes(10));
        cache.put("a", bytes(20));
        cache.put("../../b:*?", bytes(30));
        assertArrayEquals(bytes(20), cache.get("a").orElseThrow());
        assertArrayEquals(bytes(30), new DiskCache(folder.resolve("new"), 1_000_000).get("../../b:*?").orElseThrow());
        assertFalse("a key never leaves the folder", Files.exists(folder.resolve("b:*?")));
    }

    @Test
    public void theOldestEntriesAreEvicted() throws Exception
    {
        DiskCache cache = new DiskCache(folder, 4_000);
        cache.put("a", bytes(1_000));
        age(100);
        cache.put("b", bytes(1_000));
        age(100);
        cache.put("c", bytes(1_000));
        age(100);
        assertTrue("a use makes an entry young again", cache.get("a").isPresent());
        cache.put("d", bytes(1_000));
        assertTrue(cache.get("b").isEmpty());
        assertTrue(cache.get("a").isPresent());
        assertTrue(cache.get("c").isPresent());
        assertTrue(cache.get("d").isPresent());
        assertEquals(3, files().size());
    }

    @Test
    public void filesOfAnEarlierRunCount() throws Exception
    {
        new DiskCache(folder, 10_000).put("a", bytes(1_000));
        age(100);
        DiskCache cache = new DiskCache(folder, 1_500);
        cache.put("b", bytes(1_000));
        assertTrue(cache.get("a").isEmpty());
        assertTrue(cache.get("b").isPresent());
    }

    @Test
    public void evictionMakesRoomForMoreThanOneEntry() throws Exception
    {
        DiskCache cache = new DiskCache(folder, 10_000);
        for (int i = 0; i < 10; i++)
        {
            cache.put("k" + i, bytes(1_000));
        }
        assertEquals("80 percent of the limit are left", 7, files().size());
        cache.put("k10", bytes(1_000));
        cache.put("k11", bytes(1_000));
        assertEquals("and the next entries evict nothing", 9, files().size());
        assertTrue(cache.get("k2").isEmpty());
        assertTrue(cache.get("k3").isPresent());
    }

    @Test
    public void theFolderIsListedOnce() throws Exception
    {
        DiskCache cache = new DiskCache(folder, 3_500);
        cache.put("a", bytes(1_000));
        Files.write(folder.resolve("unseen"), bytes(3_000));
        cache.put("b", bytes(1_000));
        assertTrue("a listing would find too much and evict", cache.get("a").isPresent());
        new DiskCache(folder, 3_500).put("c", bytes(1_000));
        assertFalse("another start lists it again", Files.exists(folder.resolve("unseen")));
    }

    @Test
    public void entriesAreReadWhileOthersAreWrittenAndEvicted() throws Exception
    {
        DiskCache cache = new DiskCache(folder, 5_000);
        AtomicBoolean written = new AtomicBoolean();
        Thread writer = new Thread(() ->
        {
            for (int i = 0; i < 200; i++)
            {
                cache.put("k" + i % 10, bytes(1_000));
            }
            written.set(true);
        });
        writer.start();
        int damaged = 0;
        for (int i = 0; !written.get() && writer.isAlive(); i++)
        {
            Optional<byte[]> found = cache.get("k" + i % 10);
            damaged += found.isPresent() && !Arrays.equals(bytes(1_000), found.get()) ? 1 : 0;
        }
        writer.join();
        assertTrue(written.get());
        assertEquals(0, damaged);
        assertTrue("files: " + files().size(), files().size() <= 4);
    }

    @Test
    public void anEntryOverTheLimitIsNotStored() throws Exception
    {
        DiskCache cache = new DiskCache(folder, 1_500);
        cache.put("a", bytes(1_000));
        cache.put("b", bytes(2_000));
        assertTrue(cache.get("a").isPresent());
        assertTrue(cache.get("b").isEmpty());
    }

    @Test
    public void aDamagedFileIsAMissingOne() throws Exception
    {
        DiskCache cache = new DiskCache(folder, 1_000_000);
        cache.put("a", "text".repeat(1_000).getBytes(StandardCharsets.UTF_8));
        Path file = files().get(0);
        byte[] content = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(content, content.length / 2));
        assertTrue(cache.get("a").isEmpty());
        Files.writeString(file, "not compressed");
        assertTrue(cache.get("a").isEmpty());
    }

    @Test
    public void aFolderThatCannotBeWrittenIsNoFailure() throws Exception
    {
        Path file = Files.writeString(folder.resolve("file"), "");
        DiskCache cache = new DiskCache(file.resolve("cache"), 1_000);
        cache.put("a", bytes(10));
        assertTrue(cache.get("a").isEmpty());
    }
}
