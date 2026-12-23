/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.io.IOException;
import java.nio.file.Path;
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
 * is there, they are fetched without asking, and again when an older version of the plug-in wrote the kept ones.
 */
final class CatalogRules implements RuleTexts
{
    private final Path stateFolder;

    private final BooleanSupplier installed;

    private final Function<IProgressMonitor, List<DiagnosticsCatalog.Entry>> fetcher;

    /** The entries of {@link #texts}; only the reading touches them. */
    private List<DiagnosticsCatalog.Entry> entries = List.of();

    private volatile RuleTexts texts = RuleTexts.of(List.of());

    private volatile boolean known;

    private Job job;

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
     * Reads the catalogue in the background, unless it is known or being read. Must be called in the UI thread.
     *
     * @param engineWorks whether the language server is installed and works, so that it can be asked
     * @param changed called in the job when there are texts now, not {@code null}
     */
    void load(boolean engineWorks, Runnable changed)
    {
        if (known || job != null && (job.getState() != Job.NONE || !engineWorks))
        {
            return;
        }
        // A block, so that the compiler can tell which of the two kinds of job this is.
        job = Job.create(Messages.BslChecksPage_FetchJob_Name, monitor ->
        {
            read(engineWorks, monitor, changed);
        });
        job.setSystem(true);
        job.setPriority(Job.DECORATE);
        job.schedule();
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
        List<DiagnosticsCatalog.Entry> kept = RuleCatalog.load(stateFolder);
        boolean current = RuleCatalog.isCurrent(stateFolder);
        show(kept, changed);
        if (current)
        {
            known = true;
        }
        else if (engineWorks && installed.getAsBoolean())
        {
            show(fetcher.apply(monitor), changed);
            // A failure would only repeat itself; the page of the rule in the browser is still there.
            known = true;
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
    void dispose()
    {
        if (job != null)
        {
            job.cancel();
        }
    }
}
