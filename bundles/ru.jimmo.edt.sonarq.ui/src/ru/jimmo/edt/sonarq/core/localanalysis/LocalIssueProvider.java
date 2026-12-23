/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.eclipse.core.runtime.IProgressMonitor;

import com.google.gson.JsonParseException;

import ru.jimmo.edt.sonarq.core.analysis.TimeoutDownloads;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.IssueQuery;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.scope.ChangedLines;
import ru.jimmo.edt.sonarq.core.scope.ChangedLinesIssueFilter;
import ru.jimmo.edt.sonarq.core.scope.GitChangedLines;
// Layering compromise: this "core" package has no NLS/logging facility of its own (see the class javadoc),
// but the progress phase text it reports is user-visible, so it borrows the UI bundle's Messages rather than
// showing English text on a Russian EDT (issue #4).
import ru.jimmo.edt.sonarq.ui.Messages;

/**
 * Loads issues by running the BSL Language Server locally against a project's sources, instead of
 * querying a SonarQube server.
 *
 * <p>{@code projectRoot} is the EDT project location. If it has a {@code src} subdirectory (the
 * conventional layout of a 1C configuration) that subdirectory is analyzed; otherwise the project root
 * itself is analyzed. Either way {@code projectRoot} is passed as the {@code uriBasePrefix} argument to
 * {@link SarifParser#parse(Path, String, String, int)}: the language server reports absolute
 * {@code file:///} artifact locations, and relativizing them against the project root turns them into
 * {@code src/...} paths, so component keys come out as {@code <projectKey>:src/...} — matching the
 * mapping server-backed issues use for markers and navigation.
 *
 * <p>Every {@link #fetchIssues(IssueQuery, IProgressMonitor)} call resolves the language server
 * executable (a user override, or a managed download via {@link BslServerInstaller}), rewrites the
 * bundled launcher's pinned JVM heap limit to {@link #maxHeapGb} (best-effort - see
 * {@link BslServerInstaller#configureHeap}), runs the analysis with a report directory of its own, parses the
 * resulting report and removes the directory. Only the log of a failed run is kept, one for each project.
 *
 * <p>The report is streamed off disk rather than read into memory, and at most {@link #MAX_ISSUES} issues
 * are kept; a report that holds more yields a snapshot the view renders as truncated, the same way an
 * over-large server response does.
 *
 * <p>A generated checks configuration ({@code configPath}) is passed to the language server, but a
 * project-local {@code .bsl-language-server.json} always takes priority — looked up first under
 * {@code projectRoot}, then under the analyzed source directory — and, when found, is passed explicitly via
 * the {@code --configuration} flag instead of {@code configPath}. Live verification (2026-07-17) showed the
 * language server only auto-discovers this file relative to the analyzed source directory, never relative to
 * {@code projectRoot}: leaving discovery to the launcher would silently ignore a {@code projectRoot}-level
 * file, so the project file is always passed explicitly, guaranteeing it applies regardless of the launcher's
 * discovery quirks.
 *
 * <p>After a successful analysis, the parsed report's rule descriptions are persisted as a
 * {@link DiagnosticsCatalog} into the state directory, best-effort: a settings page can list every known
 * diagnostic key/name without re-running an analysis, but a failure to write that cache must never fail the
 * fetch itself, so any {@link IOException} from the write is swallowed.
 *
 * <p>When {@code baseBranch} is non-blank, the parsed issues are additionally filtered down to those on
 * lines changed relative to that branch (see {@link ChangedLinesIssueFilter}). This post-filter degrades to
 * keeping every issue when the base cannot be resolved (no repository, unknown ref) and, unlike the
 * generated checks configuration, always applies - even when the project ships its own
 * {@code .bsl-language-server.json}. The subsystem filter, by contrast, is applied upstream: it is baked
 * into the generated {@code configPath} configuration and is therefore skipped whenever a project-local
 * configuration file takes priority, exactly like the disabled-diagnostics filter.
 */
public final class LocalIssueProvider
{
    /**
     * The most issues one local analysis snapshot carries, the same number a server gives out.
     *
     * <p>A local run has no server-side paging limit of its own: a full-checks analysis of an ERP-class 1C
     * configuration can report hundreds of thousands of findings, and materializing all of them - in this
     * list, in the issue tree, and as Problems-view markers - happens inside the EDT JVM shared with the
     * modeling core, where the failure mode is an {@link OutOfMemoryError} rather than a slow view. The same
     * 10 000 the server path is capped at is the defensible ceiling here: it is the volume the view, the
     * marker synchronizer and the status line are already known to cope with, it keeps the two modes
     * consistent, and it is far beyond what anyone reviews by hand. Beyond it the snapshot degrades exactly
     * like an over-large server response - visibly truncated (see {@link IssueSnapshot#truncated()}), with
     * the true total still reported - instead of taking the IDE down.
     */
    public static final int MAX_ISSUES = 10_000;

    private static final String BSL_REPORT_DIR = "bsl-report"; //$NON-NLS-1$
    private static final String RUN_PREFIX = "run-"; //$NON-NLS-1$
    /** Older directories were left behind by a process that was killed. No analysis takes that long. */
    private static final Duration ABANDONED = Duration.ofDays(1);
    private static final String SRC_DIR_NAME = "src"; //$NON-NLS-1$
    private static final String PROJECT_CONFIG_FILE_NAME = ".bsl-language-server.json"; //$NON-NLS-1$

    private final String projectKey;
    private final Path projectRoot;
    private final Path stateDir;
    private final Path serverOverride;
    private final Path configPath;
    private final String baseBranch;
    private final int maxHeapGb;
    private final BslUpdateChannel channel;
    private final AnalyzeRunner runner;
    private final BiFunction<File, String, ChangedLines> changedLinesSource;

    /**
     * Creates the provider.
     *
     * @param projectKey the SonarQube project key used to build component keys, not {@code null}
     * @param projectRoot the EDT project location to analyze, not {@code null}
     * @param stateDir the plugin state directory to install the language server under and write reports
     *     into, not {@code null}
     * @param serverOverride a user-provided BSL Language Server executable, or {@code null} to use the
     *     managed download
     * @param configPath a generated checks configuration file to pass to the language server, or
     *     {@code null} to run with its defaults; overridden when a project-local
     *     {@code .bsl-language-server.json} is found under {@code projectRoot} or the analyzed source
     *     directory, which is then passed explicitly instead
     * @param baseBranch the git base branch or commit to filter changed lines against, not {@code null};
     *     blank means no base-branch filtering
     * @param maxHeapGb the maximum JVM heap, in gigabytes, to configure the bundled BSL Language Server
     *     with before each analysis (see {@link BslServerInstaller#configureHeap})
     * @param channel the BSL Language Server engine update channel used when resolving a managed download
     *     (see {@link BslServerInstaller#ensureServer}), not {@code null}
     * @param runner runs the headless analysis, not {@code null}
     */
    public LocalIssueProvider(String projectKey, Path projectRoot, Path stateDir, Path serverOverride,
        Path configPath, String baseBranch, int maxHeapGb, BslUpdateChannel channel, AnalyzeRunner runner)
    {
        this(projectKey, projectRoot, stateDir, serverOverride, configPath, baseBranch, maxHeapGb, channel, runner,
            GitChangedLines::compute);
    }

    /**
     * Creates the provider with an injectable changed-lines source, for tests.
     *
     * @param projectKey the SonarQube project key used to build component keys, not {@code null}
     * @param projectRoot the EDT project location to analyze, not {@code null}
     * @param stateDir the plugin state directory to install the language server under and write reports
     *     into, not {@code null}
     * @param serverOverride a user-provided BSL Language Server executable, or {@code null} to use the
     *     managed download
     * @param configPath a generated checks configuration file to pass to the language server, or
     *     {@code null} to run with its defaults; overridden when a project-local
     *     {@code .bsl-language-server.json} is found under {@code projectRoot} or the analyzed source
     *     directory, which is then passed explicitly instead
     * @param baseBranch the git base branch or commit to filter changed lines against, not {@code null};
     *     blank means no base-branch filtering
     * @param maxHeapGb the maximum JVM heap, in gigabytes, to configure the bundled BSL Language Server
     *     with before each analysis (see {@link BslServerInstaller#configureHeap})
     * @param channel the BSL Language Server engine update channel used when resolving a managed download
     *     (see {@link BslServerInstaller#ensureServer}), not {@code null}
     * @param runner runs the headless analysis, not {@code null}
     * @param changedLinesSource resolves the changed lines for a work-tree directory and base ref, not
     *     {@code null}; production code always passes {@link GitChangedLines#compute(File, String)}
     */
    LocalIssueProvider(String projectKey, Path projectRoot, Path stateDir, Path serverOverride, Path configPath,
        String baseBranch, int maxHeapGb, BslUpdateChannel channel, AnalyzeRunner runner,
        BiFunction<File, String, ChangedLines> changedLinesSource)
    {
        this.projectKey = projectKey;
        this.projectRoot = projectRoot;
        this.stateDir = stateDir;
        this.serverOverride = serverOverride;
        this.configPath = configPath;
        this.baseBranch = baseBranch;
        this.maxHeapGb = maxHeapGb;
        this.channel = channel;
        this.runner = runner;
        this.changedLinesSource = changedLinesSource;
    }

    /**
     * Runs the analysis and reads its report.
     *
     * @param query names the project; passed on to the result, not {@code null}
     * @param monitor the progress monitor, may be {@code null}
     * @return the found issues, never {@code null}
     * @throws SonarServerException when the analysis fails; its message is meant for the user
     */
    public IssueSnapshot fetchIssues(IssueQuery query, IProgressMonitor monitor) throws SonarServerException
    {
        return fetchIssues(query, executable ->
        {
            // Nobody has to know.
        }, monitor);
    }

    /**
     * Runs the analysis and reads its report.
     *
     * @param query names the project; passed on to the result, not {@code null}
     * @param starting gets the engine that is used, right before it reads the sources; an
     *     {@link UncheckedIOException} makes the analysis fail. Not {@code null}
     * @param monitor the progress monitor, may be {@code null}
     * @return the found issues, never {@code null}
     * @throws SonarServerException when the analysis fails; its message is meant for the user
     */
    public IssueSnapshot fetchIssues(IssueQuery query, Consumer<Path> starting, IProgressMonitor monitor)
        throws SonarServerException
    {
        beginProgress(monitor);
        try
        {
            reportProgress(monitor, Messages.LocalProgress_PrepareEngine);
            Path executable = serverOverride != null
                ? serverOverride
                : BslServerInstaller.ensureServer(stateDir, TimeoutDownloads::open, channel, monitor);
            configureHeapBestEffort();
            Path srcDir = sourceDirectory();
            Path projectConfig = findProjectConfigFile(srcDir);
            Path effectiveConfigPath = projectConfig != null ? projectConfig : configPath;
            reportProgress(monitor, Messages.LocalProgress_Analyzing);
            starting.accept(executable);
            SarifReport report = analyze(executable, srcDir, effectiveConfigPath, monitor);
            saveDiagnosticsCatalog(report);
            List<SonarIssue> issues = report.issues();
            if (baseBranch != null && !baseBranch.isBlank())
            {
                ChangedLines changed = changedLinesSource.apply(projectRoot.toFile(), baseBranch.trim());
                issues = ChangedLinesIssueFilter.keepChanged(issues, projectKey, projectRoot, changed);
            }
            return new IssueSnapshot(query, issues, totalFor(report, issues), Instant.now());
        }
        catch (JsonParseException e)
        {
            // A corrupt or truncated report (a killed analyzer, a full disk) is a normal, reportable
            // failure, not an internal error: reporting it as a SonarServerException puts it on the view's
            // status line like any other fetch failure instead of leaking a raw stack trace (review I2).
            throw new SonarServerException(e.getMessage(), e);
        }
        catch (IOException | UncheckedIOException e)
        {
            // removeAbandoned and, transitively, BslServerInstaller#ensureServer walk a directory tree
            // with Files.walk; a delete racing an install can make that throw the unchecked
            // UncheckedIOException instead of IOException. Catching it alongside IOException here reports
            // the race as a normal SonarServerException instead of letting it escape as an unhandled
            // RuntimeException (review minor, issue #4/#5).
            throw new SonarServerException(e.getMessage(), e);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new SonarServerException(e.getMessage(), e);
        }
        finally
        {
            if (monitor != null)
            {
                monitor.done();
            }
        }
    }

    /**
     * The total to report in the snapshot, which decides whether the view shows it as truncated.
     *
     * <p>When {@link #MAX_ISSUES} dropped part of the report, the report's own result count is the honest
     * total and the snapshot must read as truncated - exactly as an over-large server response does.
     * Otherwise the total is simply what is being shown: the base-branch post-filter legitimately removes
     * issues from a complete report, and reporting the pre-filter count there would make every filtered
     * refresh claim to be truncated.
     *
     * @param report the parsed report, not {@code null}
     * @param issues the issues left after any post-filtering, not {@code null}
     * @return the total to store in the snapshot
     */
    private static int totalFor(SarifReport report, List<SonarIssue> issues)
    {
        return report.truncated() ? report.totalResults() : issues.size();
    }

    /**
     * Starts indeterminate progress reporting for one {@link #fetchIssues} call, best-effort.
     *
     * <p>The number of files is known only minutes later, when the engine has read the metadata, and not every
     * engine tells it; a monitor that wants it implements {@link AnalysisProgress}. So any fixed total this class
     * could pick would be fake: an earlier version reported a two-step total and called {@code worked(1)} after the
     * "preparing the engine" phase, which left the Progress view bar frozen at a misleading 50% for the
     * entire "analyzing sources" phase (issue #4). {@link IProgressMonitor#UNKNOWN} makes the platform render
     * an animated, indeterminate bar instead, so {@link #fetchIssues} must never call {@code worked(...)} on
     * this monitor - doing so on an unknown-total task has undefined display behaviour.
     *
     * @param monitor the progress monitor, or {@code null} to skip progress reporting entirely
     */
    private static void beginProgress(IProgressMonitor monitor)
    {
        if (monitor != null)
        {
            monitor.beginTask(Messages.LocalProgress_Task, IProgressMonitor.UNKNOWN);
        }
    }

    /**
     * Reports the start of a named phase, best-effort.
     *
     * @param monitor the progress monitor, or {@code null} to skip progress reporting entirely
     * @param phaseName the phase name to show, not {@code null}
     */
    private static void reportProgress(IProgressMonitor monitor, String phaseName)
    {
        if (monitor != null)
        {
            monitor.subTask(phaseName);
        }
    }

    /**
     * The SonarQube project key this provider prefixes component keys with.
     *
     * <p>Exposed so callers that build the provider (the refresh-inputs factory) can assert which key was
     * resolved — in local analysis mode it is the binding's project key when configured, otherwise the
     * workspace project name.
     *
     * @return the project key, never {@code null}
     */
    public String projectKey()
    {
        return projectKey;
    }

    /**
     * The generated checks configuration file this provider was built with.
     *
     * <p>Exposed so callers that build the provider (the refresh-inputs factory) can assert which
     * configuration was generated for the current preferences, without running a fetch. This is the
     * constructor argument as given; a project-local {@code .bsl-language-server.json}, when found, still
     * takes priority at analysis time (see the class javadoc), but that override is resolved per-fetch and
     * is not reflected here.
     *
     * @return the generated checks configuration path, or {@code null} when the language server is meant
     *     to run with its defaults
     */
    public Path configPath()
    {
        return configPath;
    }

    /**
     * The maximum BSL Language Server JVM heap, in gigabytes, this provider was built with.
     *
     * <p>Exposed so callers that build the provider (the refresh-inputs factory) can assert which
     * preference value was resolved, without running a fetch.
     *
     * @return the configured maximum heap, in gigabytes
     */
    public int maxHeapGb()
    {
        return maxHeapGb;
    }

    /**
     * The BSL Language Server engine update channel this provider was built with.
     *
     * <p>Exposed so callers that build the provider (the refresh-inputs factory) can assert which preference
     * value was resolved, without running a fetch.
     *
     * @return the configured engine update channel, never {@code null}
     */
    public BslUpdateChannel channel()
    {
        return channel;
    }

    /**
     * Looks for a project-local {@code .bsl-language-server.json}, first under {@code projectRoot}, then
     * under {@code srcDir} (the directory actually analyzed).
     *
     * <p>Both locations are checked explicitly, rather than relying on the language server's own discovery,
     * because live verification (2026-07-17) showed the launcher only auto-discovers this file relative to
     * the analyzed source directory, never relative to {@code projectRoot}.
     *
     * @param srcDir the directory being analyzed, not {@code null}
     * @return the found configuration file path, or {@code null} if neither location has one
     */
    private Path findProjectConfigFile(Path srcDir)
    {
        return findProjectConfigFile(projectRoot, srcDir);
    }

    private static Path findProjectConfigFile(Path projectRoot, Path srcDir)
    {
        Path atProjectRoot = projectRoot.resolve(PROJECT_CONFIG_FILE_NAME);
        if (Files.exists(atProjectRoot))
        {
            return atProjectRoot;
        }
        Path atSrcDir = srcDir.resolve(PROJECT_CONFIG_FILE_NAME);
        return Files.exists(atSrcDir) ? atSrcDir : null;
    }

    /**
     * Returns the content of the configuration file the project itself has for the language server.
     *
     * @param projectRoot the EDT project location, not {@code null}
     * @return the text, empty when there is no such file, never {@code null}
     * @throws IOException if the file cannot be read
     */
    public static String projectConfiguration(Path projectRoot) throws IOException
    {
        Path file = findProjectConfigFile(projectRoot, sourceDirectory(projectRoot));
        return file != null ? new String(Files.readAllBytes(file), StandardCharsets.UTF_8) : ""; //$NON-NLS-1$
    }

    /**
     * Rewrites the bundled BSL Language Server's pinned heap limit to {@link #maxHeapGb}, best-effort.
     *
     * <p>A failure to rewrite the configuration file must never fail the analysis about to run: the
     * language server would simply keep whatever heap limit it already had (see
     * {@link BslServerInstaller#configureHeap}). This layer has no logging facility of its own (it must
     * stay usable headless, without the UI bundle's plugin log), so any {@link IOException} is swallowed,
     * matching the existing best-effort pattern used for {@link #saveDiagnosticsCatalog}.
     */
    private void configureHeapBestEffort()
    {
        try
        {
            BslServerInstaller.configureHeap(stateDir, maxHeapGb);
        }
        catch (IOException e)
        {
            // Best-effort heap tweak; the analysis itself must still run with whatever heap the bundled
            // launcher already has configured.
        }
    }

    /**
     * Persists the report's rule descriptions as a {@link DiagnosticsCatalog}, best-effort.
     *
     * <p>The catalog only feeds a settings page listing known diagnostics; a failure to write it must never
     * fail the fetch, so any {@link IOException} is swallowed.
     *
     * @param report the parsed report to derive catalog entries from, not {@code null}
     */
    private void saveDiagnosticsCatalog(SarifReport report)
    {
        try
        {
            DiagnosticsCatalog.save(stateDir.resolve(DiagnosticsCatalog.CATALOG_FILE_NAME),
                DiagnosticsCatalog.fromReport(report));
        }
        catch (IOException e)
        {
            // Best-effort cache for the checks preference page; the fetch itself already succeeded.
        }
    }

    /**
     * Resolves the directory to analyze: the project's {@code src} subdirectory when present, otherwise
     * the project root itself.
     *
     * @return the source directory to pass to the analyzer, never {@code null}
     */
    private Path sourceDirectory()
    {
        return sourceDirectory(projectRoot);
    }

    private static Path sourceDirectory(Path projectRoot)
    {
        Path src = projectRoot.resolve(SRC_DIR_NAME);
        return Files.isDirectory(src) ? src : projectRoot;
    }

    /**
     * Runs the analysis in a report directory of its own, because a cancelled run may still be ending.
     *
     * @param executable the language server, not {@code null}
     * @param srcDir the sources, not {@code null}
     * @param config the configuration, or {@code null}
     * @param monitor the progress monitor, or {@code null}
     * @return the parsed report, never {@code null}
     * @throws IOException if the analysis fails or its report cannot be read
     * @throws InterruptedException if the thread is interrupted
     */
    private SarifReport analyze(Path executable, Path srcDir, Path config, IProgressMonitor monitor)
        throws IOException, InterruptedException
    {
        Path reports =
            Files.createDirectories(stateDir.resolve(BSL_REPORT_DIR).resolve(SafeFileNames.segmentFor(projectKey)));
        removeAbandoned(reports);
        Path outputDir = Files.createTempDirectory(reports, RUN_PREFIX);
        try
        {
            Path sarif = runner.analyze(executable, srcDir, outputDir, config, monitor);
            return SarifParser.parse(sarif, projectKey, projectRoot.toString(), MAX_ISSUES);
        }
        catch (IOException e)
        {
            throw withKeptLog(e, outputDir.resolve(ProcessAnalyzeRunner.LOG_FILE_NAME),
                reports.resolve(ProcessAnalyzeRunner.LOG_FILE_NAME));
        }
        finally
        {
            deleteTree(outputDir);
        }
    }

    /** Saves the log the message of a failure names from being removed with the report directory. */
    private static IOException withKeptLog(IOException failure, Path log, Path kept)
    {
        if (failure.getMessage() == null || !Files.isRegularFile(log))
        {
            return failure;
        }
        try
        {
            Files.move(log, kept, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (IOException e)
        {
            failure.addSuppressed(e);
            return failure;
        }
        return new IOException(failure.getMessage().replace(log.toAbsolutePath().toString(),
            kept.toAbsolutePath().toString()), failure);
    }

    /** Removes what killed processes and earlier versions left behind. */
    private static void removeAbandoned(Path reports) throws IOException
    {
        List<Path> entries;
        try (Stream<Path> children = Files.list(reports))
        {
            entries = children.toList();
        }
        Instant oldest = Instant.now().minus(ABANDONED);
        for (Path entry : entries)
        {
            if (!entry.endsWith(ProcessAnalyzeRunner.LOG_FILE_NAME)
                && Files.getLastModifiedTime(entry).toInstant().isBefore(oldest))
            {
                deleteTree(entry);
            }
        }
    }

    /** Best-effort: what cannot be deleted now is tried again when it is abandoned. */
    private static void deleteTree(Path root)
    {
        try (Stream<Path> walk = Files.walk(root))
        {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList())
            {
                Files.delete(path);
            }
        }
        catch (IOException | UncheckedIOException e)
        {
            // This layer has no log.
        }
    }
}
