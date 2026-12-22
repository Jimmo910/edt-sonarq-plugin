/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/**
 * A light copy of the sources of a project for the live engine: every {@code *.mdo} with its content and every
 * {@code *.bsl} as an empty file.
 *
 * <p>The server learns from the files which objects and modules exist, and gets the texts of the analysed
 * modules through the protocol. The project itself is only read: links and hidden entries in it are skipped, so
 * nothing outside the source folder is reached. Everything in the mirror that has no counterpart in the sources
 * is deleted, which is why a folder that is neither empty nor marked as a mirror is refused.
 */
public final class MirrorWorkspace
{
    /** Marks a folder as a mirror. */
    static final String MARKER_NAME = ".sonarq-mirror"; //$NON-NLS-1$

    private static final String METADATA_SUFFIX = ".mdo"; //$NON-NLS-1$
    private static final String MODULE_SUFFIX = ".bsl"; //$NON-NLS-1$
    private static final String HIDDEN_PREFIX = "."; //$NON-NLS-1$

    private final Path source;
    private final Path mirror;

    /**
     * Creates the mirror of a source folder. Nothing is written until {@link #refresh(BooleanSupplier)}.
     *
     * @param source the source folder of the project, not {@code null}
     * @param mirror the folder of the mirror, created when absent, not {@code null}
     * @throws IOException if the source folder cannot be read, the folders contain each other, or the mirror
     *     folder holds something else ({@link NotAMirrorException})
     */
    public MirrorWorkspace(Path source, Path mirror) throws IOException
    {
        this.source = source.toRealPath();
        Files.createDirectories(mirror);
        this.mirror = mirror.toRealPath();
        if (this.source.startsWith(this.mirror) || this.mirror.startsWith(this.source))
        {
            throw new IOException("The mirror and the sources overlap: " + mirror); //$NON-NLS-1$
        }
        if (!isMarked())
        {
            try (Stream<Path> content = Files.list(this.mirror))
            {
                if (content.findAny().isPresent())
                {
                    throw new NotAMirrorException(mirror);
                }
            }
            Files.createFile(this.mirror.resolve(MARKER_NAME));
        }
    }

    private boolean isMarked()
    {
        return Files.isRegularFile(mirror.resolve(MARKER_NAME), LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * Makes sure that the path still leads to the mirror: the folder, or one above it, may have been moved away or
     * replaced with a link since the last use.
     *
     * @throws NotAMirrorException if it does not
     */
    private void checkRoot() throws NotAMirrorException
    {
        try
        {
            if (Files.isDirectory(mirror, LinkOption.NOFOLLOW_LINKS) && mirror.toRealPath().equals(mirror)
                && isMarked())
            {
                return;
            }
        }
        catch (IOException e)
        {
            // A path that cannot be resolved is refused like any other.
        }
        throw new NotAMirrorException(mirror);
    }

    /**
     * The root of the mirror, without links; the workspace folder of the engine.
     *
     * @return the folder, never {@code null}
     */
    public Path root()
    {
        return mirror;
    }

    /**
     * Brings the mirror up to date. Unchanged files, judged by size and time, are not touched. After a
     * cancellation or a failure the next call continues.
     *
     * @param cancelled checked for every file, not {@code null}
     * @return what was changed, never {@code null}
     * @throws NotAMirrorException if the folder has been replaced or has lost its marker
     * @throws IOException if a folder cannot be read or the mirror cannot be written
     * @throws CancellationException if {@code cancelled} became {@code true}
     */
    public synchronized MirrorChanges refresh(BooleanSupplier cancelled) throws IOException
    {
        checkRoot();
        SourceScan scan = new SourceScan(cancelled);
        Files.walkFileTree(source, scan);
        // Reading the sources of a large project takes seconds.
        checkRoot();
        // Leftovers go first: a link or a file in the place of a folder would redirect or break the copying.
        MirrorCleaner cleaner = new MirrorCleaner(scan, cancelled);
        Files.walkFileTree(mirror, cleaner);

        int copied = 0;
        int created = 0;
        Set<Path> folders = new HashSet<>();
        for (Map.Entry<Path, BasicFileAttributes> entry : scan.files.entrySet())
        {
            check(cancelled);
            Path relative = entry.getKey();
            if (cleaner.kept.contains(relative))
            {
                continue;
            }
            Path target = mirror.resolve(relative);
            if (folders.add(target.getParent()))
            {
                Files.createDirectories(target.getParent());
            }
            if (isModule(relative))
            {
                Files.createFile(target);
                created++;
            }
            else if (copy(source.resolve(relative), target, entry.getValue()))
            {
                copied++;
            }
        }
        return new MirrorChanges(copied, created, cleaner.removed);
    }

    /**
     * Copies the content and the time, but not the permissions: a read-only copy could not be replaced later.
     *
     * @param from the file of the project, not {@code null}
     * @param to the absent file of the mirror, not {@code null}
     * @param scanned the attributes found by the scan; a file changed since then is copied again next time
     * @return {@code false} if the file no longer exists
     * @throws IOException if the copying fails
     */
    private static boolean copy(Path from, Path to, BasicFileAttributes scanned) throws IOException
    {
        try (InputStream content = Files.newInputStream(from, LinkOption.NOFOLLOW_LINKS))
        {
            Files.copy(content, to);
            Files.setLastModifiedTime(to, scanned.lastModifiedTime());
            return true;
        }
        catch (NoSuchFileException e)
        {
            // Deleted since the scan; the next refresh sees the sources without it.
            return false;
        }
    }

    private static void check(BooleanSupplier cancelled)
    {
        if (cancelled.getAsBoolean())
        {
            throw new CancellationException();
        }
    }

    /**
     * Maps a file of the project to its place in the mirror. The file need not exist.
     *
     * @param sourceFile an absolute path, not {@code null}
     * @return the mirrored path, or empty for a path outside the source folder
     */
    public Optional<Path> toMirror(Path sourceFile)
    {
        return map(sourceFile, source, mirror);
    }

    /**
     * Maps a file of the mirror to its place in the project. The file need not exist.
     *
     * @param mirrorFile an absolute path, not {@code null}
     * @return the path in the project, or empty for a path outside the mirror
     */
    public Optional<Path> toSource(Path mirrorFile)
    {
        return map(mirrorFile, mirror, source);
    }

    private static Optional<Path> map(Path file, Path from, Path to)
    {
        Path normalized = file.toAbsolutePath().normalize();
        if (!normalized.startsWith(from))
        {
            // The caller may have come to the same folder through a link, as /tmp on macOS.
            normalized = resolveLinks(normalized);
        }
        return normalized.startsWith(from) ? Optional.of(to.resolve(from.relativize(normalized))) : Optional.empty();
    }

    private static Path resolveLinks(Path file)
    {
        for (Path existing = file.getParent(); existing != null; existing = existing.getParent())
        {
            if (Files.exists(existing))
            {
                try
                {
                    return existing.toRealPath().resolve(existing.relativize(file));
                }
                catch (IOException e)
                {
                    return file;
                }
            }
        }
        return file;
    }

    /**
     * Resolves the relative path of a module inside a folder.
     *
     * @param root the folder, not {@code null}
     * @param modulePath the path with forward slashes, not {@code null}
     * @return the resolved path, or empty if it is not a path of a file below {@code root}
     */
    static Optional<Path> resolve(Path root, String modulePath)
    {
        try
        {
            Path resolved = root.resolve(modulePath).normalize();
            return resolved.startsWith(root) && !resolved.equals(root) ? Optional.of(resolved) : Optional.empty();
        }
        catch (InvalidPathException e)
        {
            return Optional.empty();
        }
    }

    private static boolean isModule(Path file)
    {
        return hasSuffix(file, MODULE_SUFFIX);
    }

    private static boolean hasSuffix(Path file, String suffix)
    {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(suffix);
    }

    /** Collects the files to mirror. A folder that cannot be read fails the scan. */
    private final class SourceScan extends SimpleFileVisitor<Path>
    {
        private final Map<Path, BasicFileAttributes> files = new HashMap<>();
        private final Set<Path> folders = new HashSet<>();
        private final BooleanSupplier cancelled;

        SourceScan(BooleanSupplier cancelled)
        {
            this.cancelled = cancelled;
        }

        @Override
        public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes)
        {
            check(cancelled);
            return !folder.equals(source) && isHidden(folder) ? FileVisitResult.SKIP_SUBTREE
                : FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
        {
            check(cancelled);
            // Without FOLLOW_LINKS a link comes here as itself, not as a regular file, and is left out.
            if (attributes.isRegularFile() && !isHidden(file) && (isModule(file) || hasSuffix(file, METADATA_SUFFIX)))
            {
                Path relative = source.relativize(file);
                files.put(relative, attributes);
                for (Path parent = relative.getParent(); parent != null && folders.add(parent);)
                {
                    parent = parent.getParent();
                }
            }
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException
        {
            if (failure instanceof NoSuchFileException)
            {
                return FileVisitResult.CONTINUE;
            }
            throw failure;
        }

        private static boolean isHidden(Path file)
        {
            return file.getFileName().toString().startsWith(HIDDEN_PREFIX);
        }
    }

    /** Deletes from the mirror what is not in the scan or differs from it, and collects what is up to date. */
    private final class MirrorCleaner extends SimpleFileVisitor<Path>
    {
        private final Set<Path> kept = new HashSet<>();
        private final SourceScan scan;
        private final BooleanSupplier cancelled;
        private int removed;

        MirrorCleaner(SourceScan scan, BooleanSupplier cancelled)
        {
            this.scan = scan;
            this.cancelled = cancelled;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
        {
            check(cancelled);
            Path relative = mirror.relativize(file);
            if (relative.toString().equals(MARKER_NAME))
            {
                return FileVisitResult.CONTINUE;
            }
            BasicFileAttributes original = scan.files.get(relative);
            if (original != null && attributes.isRegularFile() && isCurrent(relative, attributes, original))
            {
                kept.add(relative);
                return FileVisitResult.CONTINUE;
            }
            // For a link this deletes the link and not its target.
            Files.delete(file);
            if (original == null)
            {
                removed++;
            }
            return FileVisitResult.CONTINUE;
        }

        private boolean isCurrent(Path relative, BasicFileAttributes attributes, BasicFileAttributes original)
        {
            if (isModule(relative))
            {
                return attributes.size() == 0;
            }
            // Not every file system keeps fractions of a millisecond in a copied time.
            return attributes.size() == original.size()
                && attributes.lastModifiedTime().toMillis() == original.lastModifiedTime().toMillis();
        }

        @Override
        public FileVisitResult postVisitDirectory(Path folder, IOException failure) throws IOException
        {
            if (failure != null)
            {
                throw failure;
            }
            if (!folder.equals(mirror) && !scan.folders.contains(mirror.relativize(folder)))
            {
                Files.delete(folder);
                removed++;
            }
            return FileVisitResult.CONTINUE;
        }
    }
}
