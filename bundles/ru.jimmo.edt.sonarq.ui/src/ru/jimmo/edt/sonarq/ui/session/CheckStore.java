/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.BufferedWriter;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.eclipse.core.runtime.Platform;

import ru.jimmo.edt.sonarq.core.localanalysis.SafeFileNames;

/**
 * Keeps the last finished check of the whole project of every workspace project in the folder of the plug-in, one
 * compressed file each. So a list that took long to make, and that no server has, survives a restart.
 *
 * <p>A file is replaced as a whole, and its checksum tells a damaged one. The files written longest ago are deleted
 * when there are too many. All methods may be called from any thread.
 * Those that use the files are slow and exclude each other.
 */
public final class CheckStore
{
    /** The largest file in bytes. */
    private static final long MAX_PACKED = 32L << 20;

    /** The most bytes a file may unpack to. */
    private static final long MAX_UNPACKED = 128L << 20;

    /** The checks of so many projects are kept. */
    private static final int MAX_FILES = 20;

    private static final String SUFFIX = ".json.gz"; //$NON-NLS-1$

    private static final String TEMPORARY = ".tmp"; //$NON-NLS-1$

    private final Path folder;

    private final int maxFiles;

    private final long maxPacked;

    private final long maxUnpacked;

    /** By the name of the project. Guarded by itself. */
    private final Map<String, ProjectLane> lanes = new HashMap<>();

    /**
     * @param folder the folder for the files, created when needed, not {@code null}
     */
    public CheckStore(Path folder)
    {
        this(folder, MAX_FILES, MAX_PACKED, MAX_UNPACKED);
    }

    CheckStore(Path folder, int maxFiles, long maxPacked, long maxUnpacked)
    {
        this.folder = folder;
        this.maxFiles = maxFiles;
        this.maxPacked = maxPacked;
        this.maxUnpacked = maxUnpacked;
    }

    /**
     * Gives the lane for the work with the check of a project. It outlives the sessions, so that a project opened again
     * sees what the session before it still had to write.
     *
     * @param project the name of the project, not {@code null}
     * @param pool runs the work, not {@code null}
     * @return the lane, the same one for the same project and pool, never {@code null}
     */
    Executor laneOf(String project, Executor pool)
    {
        synchronized (lanes)
        {
            ProjectLane known = lanes.get(project);
            if (known == null || known.pool() != pool)
            {
                known = new ProjectLane(pool, new SerialLane(pool, failure -> Platform.getLog(CheckStore.class)
                    .warn("The kept check of the project cannot be used", failure))); //$NON-NLS-1$
                lanes.put(project, known);
            }
            return known.lane();
        }
    }

    /**
     * @param project the name of the project, not {@code null}
     * @param projectFolder its folder, not {@code null}
     * @param conditions the present conditions, not {@code null}
     * @return the last check, empty when there is none, it is of no use here or its file is damaged or too big
     */
    synchronized Optional<StoredCheck> read(String project, Path projectFolder, CheckConditions conditions)
    {
        Path file = fileOf(project);
        try
        {
            if (!Files.isRegularFile(file) || Files.size(file) > maxPacked)
            {
                return Optional.empty();
            }
            try (InputStream packed = Files.newInputStream(file);
                Reader input = new InputStreamReader(new LimitedInput(new GZIPInputStream(packed), maxUnpacked),
                    StandardCharsets.UTF_8))
            {
                return Optional.ofNullable(CheckCodec.read(input, project, projectFolder.toString(), conditions));
            }
        }
        catch (IOException | RuntimeException e)
        {
            // Gson and the parsers of the values have a different unchecked exception for each defect.
            return Optional.empty();
        }
    }

    /**
     * Keeps a check instead of the earlier one of the project.
     *
     * @param project the name of the project, not {@code null}
     * @param projectFolder its folder, not {@code null}
     * @param check the check, not {@code null}
     * @throws IOException if it cannot be written or is too big; the earlier one is deleted then, because it would
     *     come back as the last one
     */
    synchronized void write(String project, Path projectFolder, StoredCheck check) throws IOException
    {
        Path file = fileOf(project);
        Path temporary = file.resolveSibling(file.getFileName() + TEMPORARY);
        try
        {
            Files.createDirectories(folder);
            try (OutputStream packed = Files.newOutputStream(temporary);
                Writer output = new BufferedWriter(new OutputStreamWriter(
                    new LimitedOutput(new GZIPOutputStream(packed), maxUnpacked), StandardCharsets.UTF_8)))
            {
                CheckCodec.write(output, project, projectFolder.toString(), check);
            }
            if (Files.size(temporary) > maxPacked)
            {
                throw new IOException("The result of the check is too big to be kept"); //$NON-NLS-1$
            }
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        catch (IOException | RuntimeException e)
        {
            deleteAfter(e, file);
            throw e;
        }
        finally
        {
            Files.deleteIfExists(temporary);
        }
        deleteOldest(file);
    }

    private static void deleteAfter(Exception failure, Path file)
    {
        try
        {
            Files.deleteIfExists(file);
        }
        catch (IOException e)
        {
            failure.addSuppressed(e);
        }
    }

    /**
     * Forgets the check of a project.
     *
     * @param project the name of the project, not {@code null}
     * @throws IOException if its file cannot be deleted
     */
    synchronized void delete(String project) throws IOException
    {
        Files.deleteIfExists(fileOf(project));
    }

    private void deleteOldest(Path written) throws IOException
    {
        Map<Path, FileTime> times = new HashMap<>();
        try (Stream<Path> files = Files.list(folder))
        {
            for (Path file : files.filter(path -> path.toString().endsWith(SUFFIX) && !path.equals(written)).toList())
            {
                try
                {
                    times.put(file, Files.getLastModifiedTime(file));
                }
                catch (NoSuchFileException e)
                {
                    // The user removed it meanwhile.
                }
            }
        }
        List<Path> oldest = times.keySet().stream().sorted(Comparator.comparing(times::get))
            .limit(Math.max(0, times.size() + 1L - maxFiles)).toList();
        for (Path file : oldest)
        {
            Files.deleteIfExists(file);
        }
    }

    private Path fileOf(String project)
    {
        return folder.resolve(SafeFileNames.segmentFor(project) + SUFFIX);
    }

    /**
     * The lane of one project.
     *
     * @param pool runs its work
     * @param lane the lane
     */
    private record ProjectLane(Executor pool, Executor lane)
    {
    }

    /** Fails when more is written than may be read later. */
    private static final class LimitedOutput extends FilterOutputStream
    {
        private long left;

        LimitedOutput(OutputStream output, long limit)
        {
            super(output);
            this.left = limit;
        }

        @Override
        public void write(int value) throws IOException
        {
            count(1);
            out.write(value);
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException
        {
            count(length);
            out.write(buffer, offset, length);
        }

        private void count(int bytes) throws IOException
        {
            left -= bytes;
            if (left < 0)
            {
                throw new IOException("The result of the check is too big to be kept"); //$NON-NLS-1$
            }
        }
    }

    /** Fails when there is more to read than allowed, because a small file may unpack to a very big one. */
    private static final class LimitedInput extends FilterInputStream
    {
        private long left;

        LimitedInput(InputStream input, long limit)
        {
            super(input);
            this.left = limit;
        }

        @Override
        public int read() throws IOException
        {
            int value = super.read();
            count(value >= 0 ? 1 : 0);
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException
        {
            int count = super.read(buffer, offset, length);
            count(Math.max(0, count));
            return count;
        }

        private void count(int bytes) throws IOException
        {
            left -= bytes;
            if (left < 0)
            {
                throw new IOException("The file is too big"); //$NON-NLS-1$
            }
        }
    }
}
