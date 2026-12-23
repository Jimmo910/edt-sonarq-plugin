/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.analysis.Processes;
import ru.jimmo.edt.sonarq.core.analysis.SecretScrubber;
// Layering compromise, as in LocalIssueProvider: this "core" package has no NLS facility of its own, but the
// whole analysis-failure message below (its out-of-memory hint, its exit-code headline and the pointer to the
// full log) is shown to the user on the view's status line and in the details dialog, so it borrows the UI
// bundle's Messages rather than putting hardcoded English on a Russian EDT.
import ru.jimmo.edt.sonarq.ui.Messages;

/**
 * Runs the BSL Language Server native launcher as an external process.
 *
 * <p>The launcher is invoked directly through {@link ProcessBuilder} (no shell, no {@code -jar}
 * indirection; see {@link BslAnalyzeCommand}). Standard output and error are merged
 * ({@link ProcessBuilder#redirectErrorStream(boolean)}) and pumped to {@code <outputDir>/analyze.log} on
 * a daemon thread, except for the progress ({@link EngineOutput}), which a monitor that implements
 * {@link AnalysisProgress} is told, while the calling thread polls {@code process.waitFor} with a short
 * timeout so it can check the monitor for cancellation in between. A cancelled monitor destroys the process and raises
 * {@link OperationCanceledException}; a non-zero exit raises an {@link IOException} carrying the absolute
 * path to the full log file and the tail of the log (BSL LS itself does not name the offending module, so
 * pointing at the full log is the best we can do). The wait is also wrapped so that an
 * {@link InterruptedException} on the calling thread (e.g.
 * an {@code Eclipse Job} being cancelled from outside the monitor) destroys the process the same way
 * before the exception is rethrown — the process must never be left running just because the thread
 * that was waiting on it gave up.
 *
 * <p>This class was verified against a live run of the native launcher (task L2 smoke run against a real
 * 1C source tree, which confirmed the fixed {@code bsl-ls.sarif} output file name used by
 * {@link BslAnalyzeCommand}). Spawning the real native launcher in a headless unit test is still out of
 * scope, but the interrupted-thread teardown path is covered by a headless test that runs a throwaway
 * long-lived script in its place (see {@code ProcessAnalyzeRunnerTest}); command construction alone is
 * covered by {@code BslAnalyzeCommandTest}.
 *
 * <p>The child process's working directory is pinned to the analyzed source directory (see
 * {@link #analyze}) because the BSL Language Server relativizes each analyzed file's path against the
 * process's current working directory; if that directory sits on a different drive than the sources
 * (Windows only), {@code Path.relativize} throws {@code IllegalArgumentException: 'other' has different
 * root}, surfacing as {@code IllegalStateException: Error analyzing files ...}. This was only masked so
 * far because the test stand and its workspace happen to share the same drive letter. Verified live
 * 2026-07-17: the exact launcher invocation crashes when the process cwd is on {@code C:} while the
 * source tree is on {@code E:}, and succeeds once the cwd is moved onto the source tree's drive.
 *
 * <p>The child process's JVM max heap is capped two ways, belt-and-suspenders: primarily through the
 * {@code _JAVA_OPTIONS} environment variable (see {@link #analyze} and {@link #mergeJavaOptions}), which
 * every standard JVM launcher honors regardless of the jpackage app-image layout, and as a fallback
 * through {@link BslServerInstaller#configureHeap} rewriting the launcher's {@code .cfg} file (invoked by
 * {@link LocalIssueProvider#configureHeapBestEffort}) before this class is ever called. Both are set to
 * the same value; the environment variable was verified live against the real 1.0.4 native build
 * (2026-07-19): {@code _JAVA_OPTIONS=-Xmx16m} makes the JVM print {@code Picked up _JAVA_OPTIONS: -Xmx16m}
 * to stdout and the analysis then fails with an {@link OutOfMemoryError}, confirming it overrides the
 * {@code .cfg} file's {@code java-options=-Xmx4g}.
 */
public final class ProcessAnalyzeRunner implements AnalyzeRunner
{
    static final String LOG_FILE_NAME = "analyze.log"; //$NON-NLS-1$
    private static final String SARIF_FILE_NAME = "bsl-ls.sarif"; //$NON-NLS-1$
    private static final String PUMP_THREAD_NAME = "sonarq-bsl-ls-output"; //$NON-NLS-1$
    private static final String EMPTY = ""; //$NON-NLS-1$
    private static final String OUT_OF_MEMORY_MARKER = "OutOfMemoryError"; //$NON-NLS-1$
    private static final String JAVA_OPTIONS_ENV_VAR = "_JAVA_OPTIONS"; //$NON-NLS-1$
    private static final String XMX_FLAG_PREFIX = "-Xmx"; //$NON-NLS-1$
    private static final String HEAP_UNIT_SUFFIX = "g"; //$NON-NLS-1$

    private static final long POLL_MILLIS = 500L;
    private static final long PUMP_JOIN_MILLIS = 2000L;
    private static final int CHUNK_SIZE = 8192;
    private static final int LOG_TAIL_LINES = 20;

    /** The size of the window read from the end of the log file by {@link #tailLog}, in bytes. */
    private static final int LOG_TAIL_BYTES = 64 * 1024;

    /** The JVM max heap used when this runner is built with the no-arg constructor. */
    private static final int DEFAULT_MAX_HEAP_GB = 4;

    /** The floor {@link #maxHeapGb} is clamped to, mirroring {@code BslServerInstaller#MIN_HEAP_GB}. */
    private static final int MIN_HEAP_GB = 1;

    private final int maxHeapGb;

    /**
     * Creates a runner that caps the analysis process's JVM heap at {@link #DEFAULT_MAX_HEAP_GB} gigabytes
     * via {@code _JAVA_OPTIONS} (see {@link #analyze}).
     */
    public ProcessAnalyzeRunner()
    {
        this(DEFAULT_MAX_HEAP_GB);
    }

    /**
     * Creates a runner that caps the analysis process's JVM heap at {@code maxHeapGb} gigabytes via
     * {@code _JAVA_OPTIONS} (see {@link #analyze}).
     *
     * @param maxHeapGb the desired maximum heap, in gigabytes; clamped up to {@link #MIN_HEAP_GB} if lower
     */
    public ProcessAnalyzeRunner(int maxHeapGb)
    {
        this.maxHeapGb = Math.max(MIN_HEAP_GB, maxHeapGb);
    }

    @Override
    public Path analyze(Path serverExecutable, Path srcDir, Path outputDir, Path configPath,
        IProgressMonitor monitor) throws IOException, InterruptedException
    {
        Files.createDirectories(outputDir);
        List<String> command = BslAnalyzeCommand.build(serverExecutable, srcDir, outputDir, configPath);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(srcDir.toFile());
        builder.redirectErrorStream(true);
        Map<String, String> env = builder.environment();
        env.put(JAVA_OPTIONS_ENV_VAR, mergeJavaOptions(env.get(JAVA_OPTIONS_ENV_VAR), maxHeapGb));
        Path logFile = outputDir.resolve(LOG_FILE_NAME);

        Process process = start(builder, serverExecutable);
        RunningEngines.add(serverExecutable, process);
        AtomicReference<EngineProgress> last = new AtomicReference<>();
        Consumer<EngineProgress> listener = progress ->
        {
            last.set(progress);
            if (monitor instanceof AnalysisProgress follower)
            {
                follower.analyzed(progress);
            }
        };
        Thread pump = new Thread(() -> pumpToFile(process, logFile, listener), PUMP_THREAD_NAME);
        pump.setDaemon(true);
        pump.start();

        try
        {
            while (!process.waitFor(POLL_MILLIS, TimeUnit.MILLISECONDS))
            {
                if (monitor != null && monitor.isCanceled())
                {
                    Processes.terminate(process);
                    join(pump);
                    throw new OperationCanceledException();
                }
            }
        }
        catch (InterruptedException e)
        {
            // The calling thread gave up waiting; the process must not be left running behind it.
            Processes.terminate(process);
            join(pump);
            throw e;
        }
        join(pump);

        int exit = process.exitValue();
        if (exit != 0)
        {
            throw new IOException(failureMessage(exit, logFile, logContainsOutOfMemory(logFile), last.get()));
        }
        return outputDir.resolve(SARIF_FILE_NAME);
    }

    private static Process start(ProcessBuilder builder, Path executable) throws IOException
    {
        try
        {
            return builder.start();
        }
        catch (IOException e)
        {
            throw Files.exists(executable) ? e
                : new IOException(NLS.bind(Messages.LocalAnalysis_NoEngineFile, executable), e);
        }
    }

    /**
     * Composes the user-facing message of the {@link IOException} raised on a non-zero exit.
     *
     * <p>Every word of it comes from the localized {@link Messages} bundle: this is the headline the user
     * actually reads on the view's status line (and in the details dialog) on every failed local analysis,
     * out-of-memory or not, so leaving any of it as an English literal would show English text on a Russian
     * EDT. Only the actionable parts are interpolated: the exit code, the <em>absolute</em> path of the full
     * log, and the tail of that log - BSL LS never names the module that failed to parse, so pointing at the
     * log is the best that can be done.
     *
     * <p>Package-private so the headless test fragment can assert that the composition is exactly this and
     * carries no hardcoded wording of its own.
     *
     * @param exit the process exit code
     * @param logFile the merged output log file, not {@code null}
     * @param outOfMemory {@code true} when the log mentions an {@code OutOfMemoryError}, which prepends the
     *     actionable heap hint
     * @param last the last progress, which is not in the log, or {@code null} when there was none
     * @return the failure message, never {@code null}
     */
    static String failureMessage(int exit, Path logFile, boolean outOfMemory, EngineProgress last)
    {
        String hint = outOfMemory ? Messages.LocalAnalysis_OutOfMemory + System.lineSeparator() : EMPTY;
        String checked = last == null ? EMPTY : NLS.bind(Messages.LocalAnalysis_Checked, Integer.valueOf(last.done()),
            Integer.valueOf(last.total())) + System.lineSeparator();
        return hint + NLS.bind(Messages.LocalAnalysis_ExitCode, Integer.valueOf(exit)) + System.lineSeparator()
            + checked + NLS.bind(Messages.LocalAnalysis_FullLog, logFile.toAbsolutePath()) + System.lineSeparator()
            + tailLog(logFile);
    }

    /**
     * Builds the {@code _JAVA_OPTIONS} value to set on the analysis process's environment, appending our
     * heap cap to whatever the user (or the calling process's own environment) already set there.
     *
     * <p>Appending, rather than replacing, preserves any user-set {@code _JAVA_OPTIONS} the child process
     * would otherwise have inherited; putting our {@code -Xmx} flag last means it wins, since the JVM
     * applies later {@code -Xmx} occurrences over earlier ones. This variable takes priority over the
     * launcher's own {@code .cfg} file heap setting - verified live against the real 1.0.4 native build
     * (see the class javadoc) - which is why {@link #analyze} sets it in addition to, not instead of,
     * {@link BslServerInstaller#configureHeap}.
     *
     * @param existing the analysis process's inherited {@code _JAVA_OPTIONS} value, or {@code null}/blank
     *     if unset
     * @param maxHeapGb the desired maximum heap, in gigabytes; clamped up to {@link #MIN_HEAP_GB} if lower
     * @return the {@code _JAVA_OPTIONS} value to set, never {@code null}
     */
    static String mergeJavaOptions(String existing, int maxHeapGb)
    {
        String xmxFlag = XMX_FLAG_PREFIX + Math.max(MIN_HEAP_GB, maxHeapGb) + HEAP_UNIT_SUFFIX;
        if (existing == null || existing.isBlank())
        {
            return xmxFlag;
        }
        return existing.strip() + ' ' + xmxFlag;
    }

    /**
     * Pumps the process's merged output stream to the log file in fixed-size chunks until the stream
     * ends.
     *
     * @param process the running process, not {@code null}
     * @param logFile the file to write the merged output to, not {@code null}
     * @param listener gets the progress, which is not written, not {@code null}
     */
    private static void pumpToFile(Process process, Path logFile, Consumer<EngineProgress> listener)
    {
        try (InputStream in = process.getInputStream();
            OutputStream out = new BufferedOutputStream(Files.newOutputStream(logFile)))
        {
            EngineOutput output = new EngineOutput(out, listener);
            try
            {
                byte[] buffer = new byte[CHUNK_SIZE];
                int read = in.read(buffer);
                while (read >= 0)
                {
                    output.write(buffer, read);
                    read = in.read(buffer);
                }
            }
            finally
            {
                output.end();
            }
        }
        catch (IOException e)
        {
            // The stream closes when the process is destroyed; nothing actionable to report here.
        }
    }

    /**
     * Reads the last {@value #LOG_TAIL_LINES} lines of the log file, for inclusion in a failure message.
     *
     * <p>Only the final {@value #LOG_TAIL_BYTES} bytes of the file are ever read into memory. A failing
     * analysis of a large configuration can leave a log of hundreds of megabytes - the language server prints
     * a line per analyzed file, and a parse failure typically comes at the end of a long run - and pulling all
     * of it into a {@code List<String>} just to keep twenty lines is exactly the wrong thing to do while
     * reporting a failure.
     *
     * <p>The window is decoded as UTF-8 starting from the first line break inside it, so a multi-byte
     * character straddling the window boundary is dropped rather than decoded as replacement characters; a
     * window that holds no line break at all is decoded whole (a single very long line, e.g. a stack-trace
     * free {@code IllegalStateException} banner). Package-private so the headless test fragment can drive it
     * against a real file.
     *
     * @param logFile the log file, not {@code null}
     * @return the tail of the log, or an empty string if it cannot be read
     */
    static String tailLog(Path logFile)
    {
        try (SeekableByteChannel channel = Files.newByteChannel(logFile, StandardOpenOption.READ))
        {
            long size = channel.size();
            long from = Math.max(0L, size - LOG_TAIL_BYTES);
            ByteBuffer buffer = ByteBuffer.allocate((int)Math.min(size, LOG_TAIL_BYTES));
            channel.position(from);
            while (buffer.hasRemaining() && channel.read(buffer) >= 0)
            {
                // Reading until the requested window is full or the file ends.
            }
            return lastLines(decodeTail(buffer.array(), buffer.position(), from > 0L));
        }
        catch (IOException e)
        {
            return EMPTY;
        }
    }

    /**
     * Decodes a tail window as UTF-8, skipping the partial first line when the window does not start at the
     * beginning of the file.
     *
     * @param window the bytes read from the end of the file, not {@code null}
     * @param length the number of valid bytes in {@code window}
     * @param partialStart {@code true} when the window starts mid-file and its first line may be truncated
     * @return the decoded text, never {@code null}
     */
    private static String decodeTail(byte[] window, int length, boolean partialStart)
    {
        int offset = 0;
        if (partialStart)
        {
            while (offset < length && window[offset] != '\n')
            {
                offset++;
            }
            if (offset < length)
            {
                offset++;
            }
            else
            {
                // No line break in the whole window: it is one long line, so decode all of it rather than
                // returning nothing at all.
                offset = 0;
            }
        }
        return new String(window, offset, length - offset, StandardCharsets.UTF_8);
    }

    /**
     * Keeps the last {@value #LOG_TAIL_LINES} lines of a decoded tail window that are not blank, without credentials:
     * the text gets into messages and into the error log.
     *
     * @param tail the decoded tail window, not {@code null}
     * @return the last lines, joined with the platform line separator, never {@code null}
     */
    private static String lastLines(String tail)
    {
        List<String> lines = tail.lines()
            .filter(line -> !line.isBlank() && !SecretScrubber.isOptionsEcho(line)).toList();
        int from = Math.max(0, lines.size() - LOG_TAIL_LINES);
        return SecretScrubber.scrub(String.join(System.lineSeparator(), lines.subList(from, lines.size())));
    }

    /**
     * Tells whether the log file's content mentions an {@code OutOfMemoryError}, so a non-zero exit caused
     * by the bundled BSL Language Server running out of its configurable heap limit - set via
     * {@code _JAVA_OPTIONS} (see {@link #analyze} and {@link #mergeJavaOptions}) and, as a fallback,
     * {@code BslServerInstaller#configureHeap} - can be reported with an actionable hint instead of a bare
     * exit code - the language server itself gives no other indication of the cause.
     *
     * <p>Scanned line by line rather than by reading the whole file into a {@link String}: the marker can sit
     * anywhere in the log, so the whole file has to be looked at, but a failing run's log can be very large
     * (see {@link #tailLog}) and only one line of it needs to be in memory at a time.
     *
     * @param logFile the merged output log file, not {@code null}
     * @return {@code true} if the log file could be read and its content contains the marker
     */
    private static boolean logContainsOutOfMemory(Path logFile)
    {
        try (Stream<String> lines = Files.lines(logFile, StandardCharsets.UTF_8))
        {
            return lines.anyMatch(line -> line.contains(OUT_OF_MEMORY_MARKER));
        }
        catch (IOException | UncheckedIOException e)
        {
            // UncheckedIOException: Files.lines reports a malformed UTF-8 sequence lazily, while streaming.
            return false;
        }
    }

    /**
     * Joins the output-pump thread, restoring the interrupt flag if interrupted while waiting.
     *
     * @param thread the pump thread, not {@code null}
     */
    private static void join(Thread thread)
    {
        try
        {
            thread.join(PUMP_JOIN_MILLIS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }
}
