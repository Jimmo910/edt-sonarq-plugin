/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * A folder with compressed entries that is kept below a size. When it grows over the limit, the entries that were
 * not used for the longest time are deleted, more than necessary, so that this does not happen again with the next one.
 *
 * <p>The folder is listed once; after that the sizes are kept in memory. Readers never wait for a writer: a file is
 * replaced as a whole.
 *
 * <p>A file is named by the hash of its key, so a name reveals nothing and any key is safe. The checksum of the
 * compressed data makes a damaged file a missing one. Failures to write are not reported: the cache only saves
 * requests.
 */
final class DiskCache
{
    private static final String TEMPORARY = ".tmp"; //$NON-NLS-1$

    /** What eviction leaves, in percent of the limit. */
    private static final int KEPT_PERCENT = 80;

    private final Path folder;

    private final long limit;

    /** Held while files are written, listed or deleted. */
    private final Object writing = new Object();

    /** The sizes by file name, the least recently used first. Guarded by itself, and only for moments. */
    private final Map<String, Long> sizes = new LinkedHashMap<>(16, 0.75f, true);

    /** Whether {@link #sizes} has all files. Guarded by {@link #writing}. */
    private boolean listed;

    /** The sum of {@link #sizes}. Guarded by {@link #writing}. */
    private long total;

    private record Entry(String name, FileTime used, long size)
    {
    }

    /**
     * @param folder the folder, created when needed, not {@code null}
     * @param limit the largest total size in bytes
     */
    DiskCache(Path folder, long limit)
    {
        this.folder = folder;
        this.limit = limit;
    }

    /**
     * @param key the key, not {@code null}
     * @return the content, empty when there is none or it is damaged
     */
    Optional<byte[]> get(String key)
    {
        Path file = fileOf(key);
        byte[] content;
        try (GZIPInputStream input = new GZIPInputStream(new ByteArrayInputStream(Files.readAllBytes(file))))
        {
            content = input.readAllBytes();
        }
        catch (IOException e)
        {
            return Optional.empty();
        }
        try
        {
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
        }
        catch (IOException e)
        {
            // The entry only looks older than it is.
        }
        synchronized (sizes)
        {
            // Moves the entry to the end.
            sizes.get(file.getFileName().toString());
        }
        return Optional.of(content);
    }

    /**
     * Stores an entry, replacing the one with the same key.
     *
     * @param key the key, not {@code null}
     * @param content the content, not {@code null}
     */
    void put(String key, byte[] content)
    {
        try
        {
            byte[] packed = pack(content);
            if (packed.length <= limit)
            {
                synchronized (writing)
                {
                    write(fileOf(key), packed);
                }
            }
        }
        catch (IOException | UncheckedIOException e)
        {
            synchronized (writing)
            {
                // Listed anew next time: it is not known how far the writing got.
                listed = false;
            }
        }
    }

    private void write(Path file, byte[] packed) throws IOException
    {
        Files.createDirectories(folder);
        if (!listed)
        {
            list();
        }
        Path temporary = file.resolveSibling(file.getFileName() + TEMPORARY);
        Files.write(temporary, packed);
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        List<String> evicted;
        synchronized (sizes)
        {
            Long replaced = sizes.put(file.getFileName().toString(), Long.valueOf(packed.length));
            total += packed.length - (replaced != null ? replaced.longValue() : 0);
            evicted = total > limit ? evict() : List.of();
        }
        for (String name : evicted)
        {
            Files.deleteIfExists(folder.resolve(name));
        }
    }

    /** Forgets the entries to delete and returns their names. The last entry is the one just written and stays. */
    private List<String> evict()
    {
        long kept = limit / 100 * KEPT_PERCENT + limit % 100 * KEPT_PERCENT / 100;
        List<String> evicted = new ArrayList<>();
        Iterator<Map.Entry<String, Long>> entries = sizes.entrySet().iterator();
        while (total > kept && sizes.size() > 1)
        {
            Map.Entry<String, Long> entry = entries.next();
            evicted.add(entry.getKey());
            total -= entry.getValue().longValue();
            entries.remove();
        }
        return evicted;
    }

    private void list() throws IOException
    {
        List<Entry> entries = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder))
        {
            for (Path file : (Iterable<Path>)files::iterator)
            {
                try
                {
                    BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
                    if (attributes.isRegularFile())
                    {
                        entries.add(new Entry(file.getFileName().toString(), attributes.lastModifiedTime(),
                            attributes.size()));
                    }
                }
                catch (NoSuchFileException e)
                {
                    // Another workbench or the user removed it meanwhile.
                }
            }
        }
        entries.sort(Comparator.comparing(Entry::used));
        synchronized (sizes)
        {
            sizes.clear();
            entries.forEach(entry -> sizes.put(entry.name(), Long.valueOf(entry.size())));
        }
        total = entries.stream().mapToLong(Entry::size).sum();
        listed = true;
    }

    private static byte[] pack(byte[] content) throws IOException
    {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (GZIPOutputStream output = new GZIPOutputStream(packed))
        {
            output.write(content);
        }
        return packed.toByteArray();
    }

    private Path fileOf(String key)
    {
        try
        {
            byte[] hash = MessageDigest.getInstance("SHA-256") //$NON-NLS-1$
                .digest(key.getBytes(StandardCharsets.UTF_8));
            return folder.resolve(HexFormat.of().formatHex(hash) + ".gz"); //$NON-NLS-1$
        }
        catch (NoSuchAlgorithmException e)
        {
            // SHA-256 is required of every Java platform.
            throw new IllegalStateException(e);
        }
    }
}
