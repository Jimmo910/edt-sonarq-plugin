/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.jobs.Job;

import ru.jimmo.edt.sonarq.core.localanalysis.BslServerInstaller;
import ru.jimmo.edt.sonarq.core.localanalysis.DiagnosticsCatalog;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.issues.RuleTexts;
import ru.jimmo.edt.sonarq.ui.settings.RuleCatalog;

/**
 * The names and descriptions of the rules for the issues view. They come from the downloaded language server: once it
 * is there, they are fetched without asking, and again when an older version of the plug-in wrote the kept ones. A
 * check of the whole project brings them too.
 */
final class CatalogRules implements RuleTexts
{
    private final Path stateFolder;

    private final BooleanSupplier installed;

    private final Function<IProgressMonitor, List<DiagnosticsCatalog.Entry>> fetcher;

    /** The entries of {@link #texts}; only the reading touches them. */
    private List<DiagnosticsCatalog.Entry> entries = List.of();

    private volatile RuleTexts texts = RuleTexts.of(List.of());

    /** Whether the texts are those of the present catalogue. */
    private volatile boolean known;

    /** Whether the language server was asked in vain; that would only repeat itself. */
    private volatile boolean fetchFailed;

    /** The last job, {@code null} before the first one. Guarded by this object, like all fields below. */
    private Job job;

    /** Whether the job has not finished reading. */
    private boolean reading;

    /** Whether something happened during the reading that needs another one. */
    private boolean again;

    /** Whether the language server can be asked by the next reading. */
    private boolean engineToAsk;

    /** Whether the engine that works now was taken into account. */
    private boolean engineSeen;

    /** The last check of a whole project taken into account, or {@code null}. */
    private Instant lastCheck;

    /**
     * @param stateFolder the folder for the state of the plug-in, not {@code null}
     */
    CatalogRules(Path stateFolder)
    {
        this.stateFolder = stateFolder;
        installed = () -> BslServerInstaller.isInstalled(stateFolder);
        fetcher = this::fetch;
    }

    /**
     * For tests, without a language server.
     *
     * @param stateFolder the folder for the state of the plug-in, not {@code null}
     * @param installed whether the language server is there, not {@code null}
     * @param fetcher asks it for the catalogue, not {@code null}
     */
    CatalogRules(Path stateFolder, BooleanSupplier installed,
        Function<IProgressMonitor, List<DiagnosticsCatalog.Entry>> fetcher)
    {
        this.stateFolder = stateFolder;
        this.installed = installed;
        this.fetcher = fetcher;
    }

    @Override
    public Optional<DiagnosticsCatalog.Entry> find(String rule)
    {
        return texts.find(rule);
    }

    @Override
    public Object revision()
    {
        return texts;
    }

    /**
     * Reads the catalogue in the background, unless it is known or nothing has happened since the last time that could
     * have brought it. Cheap enough to be called at every change. What happens during a reading leads to one more in
     * the same job.
     *
     * @param engineWorks whether the language server is installed and works, so that it can be asked
     * @param checkedAt when the last check of the whole project ended, which stores the catalogue, or {@code null}
     * @param changed called in the job when there are texts now, not {@code null}
     * @return the started job, or {@code null} when none was needed
     */
    synchronized Job load(boolean engineWorks, Instant checkedAt, Runnable changed)
    {
        engineSeen &= engineWorks;
        boolean newEngine = engineWorks && !engineSeen && !fetchFailed;
        boolean newCheck = checkedAt != null && (lastCheck == null || checkedAt.isAfter(lastCheck));
        if (known || job != null && !newEngine && !newCheck)
        {
            return null;
        }
        engineSeen = engineWorks;
        engineToAsk = engineWorks;
        if (newCheck)
        {
            lastCheck = checkedAt;
        }
        if (reading)
        {
            again = true;
            return null;
        }
        reading = true;
        // A block, so that the compiler can tell which of the two kinds of job this is.
        job = Job.create(Messages.BslChecksPage_FetchJob_Name, monitor ->
        {
            readAll(monitor, changed);
        });
        job.setSystem(true);
        job.setPriority(Job.DECORATE);
        job.schedule();
        return job;
    }

    private void readAll(IProgressMonitor monitor, Runnable changed)
    {
        boolean finished = false;
        try
        {
            do
            {
                read(canAskEngine(), monitor, changed);
                finished = isFinished(monitor);
            }
            while (!finished);
        }
        finally
        {
            if (!finished)
            {
                stopReading();
            }
        }
    }

    private synchronized boolean canAskEngine()
    {
        return engineToAsk;
    }

    private synchronized boolean isFinished(IProgressMonitor monitor)
    {
        reading = again && !known && !monitor.isCanceled();
        again = false;
        return !reading;
    }

    private synchronized void stopReading()
    {
        reading = false;
        again = false;
    }

    /**
     * Reads the kept catalogue, and fetches it when there is none or an older version of the plug-in wrote it. The
     * older one serves until then. This is the work of {@link #load}.
     *
     * @param engineWorks whether the language server can be asked
     * @param monitor cancels the work, not {@code null}
     * @param changed called when there are other texts now, not {@code null}
     */
    void read(boolean engineWorks, IProgressMonitor monitor, Runnable changed)
    {
        DiagnosticsCatalog.Kept kept = RuleCatalog.read(stateFolder);
        show(kept.entries(), changed);
        if (kept.current())
        {
            known = true;
        }
        else if (engineWorks && !fetchFailed && installed.getAsBoolean())
        {
            List<DiagnosticsCatalog.Entry> fetched = fetcher.apply(monitor);
            show(fetched, changed);
            // Until a check brings them, the page of the rule in the browser is still there.
            known = !fetched.isEmpty();
            fetchFailed = !known;
        }
    }

    /** Says nothing when the texts are the same: a change makes the view ask to load again. */
    private void show(List<DiagnosticsCatalog.Entry> found, Runnable changed)
    {
        if (!found.isEmpty() && !found.equals(entries))
        {
            entries = found;
            texts = RuleTexts.of(found);
            changed.run();
        }
    }

    private List<DiagnosticsCatalog.Entry> fetch(IProgressMonitor monitor)
    {
        try
        {
            return RuleCatalog.fetch(stateFolder, monitor);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
        catch (IOException | RuntimeException e)
        {
            Platform.getLog(CatalogRules.class).warn("The rules could not be described", e); //$NON-NLS-1$
        }
        return List.of();
    }

    /** Stops reading. */
    synchronized void dispose()
    {
        if (job != null)
        {
            job.cancel();
        }
    }
}
