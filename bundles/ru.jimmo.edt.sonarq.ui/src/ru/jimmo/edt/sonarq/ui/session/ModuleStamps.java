/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

/** What all modules of a project looked like at one moment. Immutable. */
final class ModuleStamps
{
    private static final String SOURCE_FOLDER = "src"; //$NON-NLS-1$

    private static final String GIT_FOLDER = ".git"; //$NON-NLS-1$

    private static final String MODULE_SUFFIX = ".bsl"; //$NON-NLS-1$

    private static final byte[] BYTE_ORDER_MARK = "\uFEFF".getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$

    private final Path folder;

    private final Map<String, Stamp> stamps;

    private ModuleStamps(Path folder, Map<String, Stamp> stamps)
    {
        this.folder = folder;
        this.stamps = stamps;
    }

    /**
     * Reads all modules. Takes seconds for a large configuration.
     *
     * @param folder the folder of the project, not {@code null}
     * @param monitor cancels the reading, not {@code null}
     * @return the stamps by the project-relative path, never {@code null}
     * @throws IOException if a folder cannot be read
     */
    static ModuleStamps take(Path folder, IProgressMonitor monitor) throws IOException
    {
        Map<String, Stamp> stamps = new HashMap<>();
        Path source = folder.resolve(SOURCE_FOLDER);
        Files.walkFileTree(Files.isDirectory(source) ? source : folder, new SimpleFileVisitor<Path>()
        {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
            {
                return directory.endsWith(GIT_FOLDER) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
            {
                if (monitor.isCanceled())
                {
                    throw new OperationCanceledException();
                }
                if (file.toString().toLowerCase(Locale.ROOT).endsWith(MODULE_SUFFIX))
                {
                    stamps.put(folder.relativize(file).toString().replace('\\', '/'), Stamp.of(file, attributes));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException
            {
                if (failure instanceof NoSuchFileException)
                {
                    // Deleted meanwhile.
                    return FileVisitResult.CONTINUE;
                }
                throw failure;
            }
        });
        return new ModuleStamps(folder, Map.copyOf(stamps));
    }

    /**
     * @param path the project-relative path, not {@code null}
     * @return whether the module existed
     */
    boolean has(String path)
    {
        return stamps.containsKey(path);
    }

    /**
     * Compares size, time and content. A module that was changed and changed back counts as different too, because its
     * time is another one.
     *
     * @param later what the modules looked like later, not {@code null}
     * @return the paths of those that were changed, created or deleted meanwhile, or that cannot be read, never
     *     {@code null}
     */
    Set<String> differing(ModuleStamps later)
    {
        Set<String> paths = new HashSet<>(stamps.keySet());
        paths.addAll(later.stamps.keySet());
        paths.removeIf(path -> stamps.containsKey(path) && stamps.get(path).hash() != null
            && stamps.get(path).equals(later.stamps.get(path)));
        return paths;
    }

    /**
     * @param time a time, not {@code null}
     * @return the paths of the modules written at that time or later, never {@code null}
     */
    List<String> writtenSince(Instant time)
    {
        return stamps.entrySet().stream().filter(entry -> !entry.getValue().time().toInstant().isBefore(time))
            .map(Map.Entry::getKey).toList();
    }

    /**
     * @param path the project-relative path, not {@code null}
     * @return whether the file has the same content now
     */
    boolean isCurrent(String path)
    {
        Stamp stamp = stamps.get(path);
        return stamp != null && stamp.hash() != null && stamp.hash().equals(Stamp.hashOf(folder.resolve(path)));
    }

    /**
     * @param path the project-relative path, not {@code null}
     * @param text a text, not {@code null}
     * @return whether the module had this text; the line ends do not matter, because git may change them
     */
    boolean hasText(String path, String text)
    {
        Stamp stamp = stamps.get(path);
        return stamp != null && Stamp.hash(text.getBytes(StandardCharsets.UTF_8)).equals(stamp.hash());
    }

    /**
     * One module.
     *
     * @param size the size in bytes
     * @param time when it was written
     * @param hash the hash of the content without line ends and byte order mark, {@code null} when it cannot be read
     */
    private record Stamp(long size, FileTime time, String hash)
    {
        Stamp
        {
            Objects.requireNonNull(time);
        }

        static Stamp of(Path file, BasicFileAttributes attributes)
        {
            return new Stamp(attributes.size(), attributes.lastModifiedTime(), hashOf(file));
        }

        static String hashOf(Path file)
        {
            try
            {
                return hash(Files.readAllBytes(file));
            }
            catch (IOException e)
            {
                return null;
            }
        }

        static String hash(byte[] content)
        {
            MessageDigest digest;
            try
            {
                digest = MessageDigest.getInstance("SHA-256"); //$NON-NLS-1$
            }
            catch (NoSuchAlgorithmException e)
            {
                // Every Java platform is required to provide SHA-256.
                throw new IllegalStateException(e);
            }
            int from = startsWithMark(content) ? BYTE_ORDER_MARK.length : 0;
            for (int index = from; index < content.length; index++)
            {
                if (content[index] == '\r')
                {
                    digest.update(content, from, index - from);
                    from = index + 1;
                }
            }
            digest.update(content, from, content.length - from);
            return HexFormat.of().formatHex(digest.digest());
        }

        private static boolean startsWithMark(byte[] content)
        {
            for (int index = 0; index < BYTE_ORDER_MARK.length; index++)
            {
                if (index >= content.length || content[index] != BYTE_ORDER_MARK[index])
                {
                    return false;
                }
            }
            return true;
        }
    }
}
