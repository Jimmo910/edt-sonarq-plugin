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
 * is there, they are fetched without asking.
 */
final class CatalogRules implements RuleTexts
{
    private final Path stateFolder;

    private volatile RuleTexts texts = RuleTexts.of(List.of());

    private volatile boolean known;

    private Job job;

    /**
     * @param stateFolder the folder for the state of the plug-in, not {@code null}
     */
    CatalogRules(Path stateFolder)
    {
        this.stateFolder = stateFolder;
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
        job = Job.create(Messages.BslChecksPage_FetchJob_Name, monitor ->
        {
            List<DiagnosticsCatalog.Entry> entries = RuleCatalog.load(stateFolder);
            if (entries.isEmpty() && engineWorks && BslServerInstaller.isInstalled(stateFolder))
            {
                entries = fetch(monitor);
                // A failure would only repeat itself; the page of the rule in the browser is still there.
                known = true;
            }
            if (!entries.isEmpty())
            {
                known = true;
                texts = RuleTexts.of(entries);
                changed.run();
            }
        });
        job.setSystem(true);
        job.setPriority(Job.DECORATE);
        job.schedule();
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
