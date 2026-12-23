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
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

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
        walk(folder, monitor, (path, file, attributes) -> stamps.put(path, Stamp.of(file, attributes)));
        return new ModuleStamps(folder, Map.copyOf(stamps));
    }

    private static void walk(Path folder, IProgressMonitor monitor, ModuleVisitor visitor) throws IOException
    {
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
                    visitor.visit(folder.relativize(file).toString().replace('\\', '/'), file, attributes);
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
    }

    /**
     * @param folder the folder of the project, not {@code null}
     * @param modules stamps written earlier, not {@code null}
     * @return the stamps, never {@code null}
     */
    static ModuleStamps restore(Path folder, Collection<StoredModule> modules)
    {
        Map<String, Stamp> stamps = new HashMap<>();
        modules.forEach(module -> stamps.put(module.path(),
            new Stamp(module.size(), FileTime.fromMillis(module.millis()), module.hash())));
        return new ModuleStamps(folder, Map.copyOf(stamps));
    }

    /**
     * @param wanted tells by the path which modules are wanted, not {@code null}
     * @return the stamps of these modules in a form for the disk, without those that could not be read, never
     *     {@code null}
     */
    List<StoredModule> toStored(Predicate<String> wanted)
    {
        return stamps.entrySet().stream()
            .filter(entry -> entry.getValue().hash() != null && wanted.test(entry.getKey()))
            .map(entry -> new StoredModule(entry.getKey(), entry.getValue().size(),
                entry.getValue().time().toMillis(), entry.getValue().hash())).toList();
    }

    /**
     * @param wanted tells by the path which modules are wanted, not {@code null}
     * @return the stamps of these modules only, never {@code null}
     */
    ModuleStamps only(Predicate<String> wanted)
    {
        Map<String, Stamp> left = new HashMap<>(stamps);
        left.keySet().removeIf(wanted.negate());
        return new ModuleStamps(folder, Map.copyOf(left));
    }

    /**
     * Finds out what became of the modules. A module with the same size and time is taken for the same one without
     * reading it, unless a mistake would matter.
     *
     * @param careful the paths of the modules to read in any case, not {@code null}
     * @param monitor cancels the work, not {@code null}
     * @return the modules that exist now, never {@code null}
     * @throws IOException if a folder cannot be read
     */
    Present compareWithPresent(Set<String> careful, IProgressMonitor monitor) throws IOException
    {
        Present present = new Present(new HashSet<>(), new HashSet<>());
        walk(folder, monitor, (path, file, attributes) ->
        {
            Stamp stamp = stamps.get(path);
            boolean same = stamp != null && (!careful.contains(path) && stamp.size() == attributes.size()
                && stamp.time().toMillis() == attributes.lastModifiedTime().toMillis()
                || stamp.hash().equals(Stamp.hashOf(file)));
            (same ? present.same() : present.different()).add(path);
        });
        return present;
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

    /** Gets every module of a project. */
    @FunctionalInterface
    private interface ModuleVisitor
    {
        void visit(String path, Path file, BasicFileAttributes attributes);
    }

    /**
     * The modules of a project compared with their stamps.
     *
     * @param same the paths of those with the stamped content, not {@code null}
     * @param different the paths of the changed and the new ones, not {@code null}
     */
    record Present(Set<String> same, Set<String> different)
    {
    }

    /**
     * A stamp in a form for the disk.
     *
     * @param path the project-relative path, not {@code null}
     * @param size the size in bytes
     * @param millis when it was written, in milliseconds
     * @param hash the hash of the content, not {@code null}
     */
    record StoredModule(String path, long size, long millis, String hash)
    {
        StoredModule
        {
            Objects.requireNonNull(path);
            Objects.requireNonNull(hash);
        }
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
