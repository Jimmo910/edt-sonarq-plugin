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
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * A folder with compressed entries that is kept below a size. When it grows over the limit, the entries that were
 * not used for the longest time are deleted.
 *
 * <p>A file is named by the hash of its key, so a name reveals nothing and any key is safe. The checksum of the
 * compressed data makes a damaged file a missing one. Failures to write are not reported: the cache only saves
 * requests.
 */
final class DiskCache
{
    private static final String TEMPORARY = ".tmp"; //$NON-NLS-1$

    private final Path folder;

    private final long limit;

    /** The size of all files, negative until it is counted. */
    private long size = -1;

    private record Entry(Path file, FileTime used, long size)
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
    synchronized Optional<byte[]> get(String key)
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
        return Optional.of(content);
    }

    /**
     * Stores an entry, replacing the one with the same key.
     *
     * @param key the key, not {@code null}
     * @param content the content, not {@code null}
     */
    synchronized void put(String key, byte[] content)
    {
        try
        {
            byte[] packed = pack(content);
            if (packed.length > limit)
            {
                return;
            }
            Files.createDirectories(folder);
            Path file = fileOf(key);
            Path temporary = file.resolveSibling(file.getFileName() + TEMPORARY);
            Files.write(temporary, packed);
            long replaced = Files.exists(file) ? Files.size(file) : 0;
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            size = size < 0 ? sizeOf(entries()) : size + packed.length - replaced;
            if (size > limit)
            {
                evict(file);
            }
        }
        catch (IOException | UncheckedIOException e)
        {
            // Counted anew next time: it is not known how far the writing got.
            size = -1;
        }
    }

    private void evict(Path newest) throws IOException
    {
        List<Entry> entries = entries();
        entries.sort(Comparator.comparing(Entry::used));
        size = sizeOf(entries);
        for (Entry entry : entries)
        {
            if (size <= limit)
            {
                return;
            }
            if (!entry.file().equals(newest))
            {
                Files.deleteIfExists(entry.file());
                size -= entry.size();
            }
        }
    }

    private List<Entry> entries() throws IOException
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
                        entries.add(new Entry(file, attributes.lastModifiedTime(), attributes.size()));
                    }
                }
                catch (NoSuchFileException e)
                {
                    // Another workbench or the user removed it meanwhile.
                }
            }
        }
        return entries;
    }

    private static long sizeOf(List<Entry> entries)
    {
        return entries.stream().mapToLong(Entry::size).sum();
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
