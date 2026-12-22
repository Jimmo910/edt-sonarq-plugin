/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.Collection;
import java.util.Objects;
import java.util.Optional;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.scope.GitBlob;
import ru.jimmo.edt.sonarq.core.state.IssueMapping;

/**
 * Finds the texts of files as one analysis saw them: in the disk cache, then in git, then on the server.
 *
 * <p>Git is asked only for a branch, because the server does not tell the revision of a merge request. The server
 * gives only the text of the last analysis, so its answer counts only while that is the analysis asked for. Without a
 * known analysis there is no text.
 */
public final class AnalysedTextSource
{
    private final IServerDataClient client;

    private final ServerDataCache cache;

    private final RepositoryFacts repository;

    private final IssueMapping mapping;

    private final AnalysedScope scope;

    private final AnalysisStamp analysis;

    /** Set once the server confirmed that it has the scope. */
    private volatile boolean scopeExists;

    /**
     * @param client the client, not {@code null}
     * @param cache where texts of the server are kept, not {@code null}
     * @param repository the git repository of the workspace project, or {@code null} when there is none
     * @param mapping how files of the workspace project are called on the server, not {@code null}
     * @param scope the analysed branch or merge request, not {@code null}
     * @param analysis the analysis the issues belong to, see {@link LoadedLayer#analysis()}, not {@code null}
     */
    public AnalysedTextSource(IServerDataClient client, ServerDataCache cache, RepositoryFacts repository,
        IssueMapping mapping, AnalysedScope scope, AnalysisStamp analysis)
    {
        this.client = Objects.requireNonNull(client);
        this.cache = Objects.requireNonNull(cache);
        this.repository = repository;
        this.mapping = Objects.requireNonNull(mapping);
        this.scope = Objects.requireNonNull(scope);
        this.analysis = Objects.requireNonNull(analysis);
    }

    /**
     * Reads the text of a file. May perform network requests, so it must not run on the UI thread.
     *
     * @param path the path at the analysed revision relative to the workspace project, not {@code null}
     * @param issues the issues the server reported in this file, used to verify the text, not {@code null}
     * @param monitor stops the requests when cancelled, not {@code null}
     * @return the text or why there is none, never {@code null}
     * @throws SonarServerException if the thread was interrupted
     * @throws OperationCanceledException if the monitor was cancelled
     */
    public AnalysedText read(String path, Collection<SonarIssue> issues, IProgressMonitor monitor)
        throws SonarServerException
    {
        if (!analysis.isKnown())
        {
            return AnalysedText.unavailable(null);
        }
        String serverPath = join(mapping.pathPrefix(), path);
        Optional<String> cached = cache.text(scope, analysis, serverPath);
        if (cached.isPresent())
        {
            return AnalysedText.present(cached.get(), AnalysedText.Origin.CACHE);
        }
        if (repository != null && !scope.isMergeRequest() && analysis.revision() != null)
        {
            GitBlob blob = GitBlob.read(repository, analysis.revision(), join(repository.prefix(), path));
            if (blob.state() == GitBlob.State.PRESENT)
            {
                AnalysedText text = AnalysedText.present(blob.text(), AnalysedText.Origin.GIT);
                if (LineHashes.match(text.text(), issues))
                {
                    return text;
                }
            }
            else if (blob.state() == GitBlob.State.ABSENT && issues.isEmpty())
            {
                return AnalysedText.absent(AnalysedText.Origin.GIT);
            }
        }
        return RequestCancellation.callWith(monitor, () -> readFromServer(serverPath, issues.isEmpty()));
    }

    private AnalysedText readFromServer(String serverPath, boolean mayBeAbsent) throws SonarServerException
    {
        try
        {
            String text = readSource(serverPath, mayBeAbsent);
            // Asked after the text: an analysis that finished in between makes it doubtful.
            if (!analysis.isSameAnalysis(AnalysisStamps.read(client, scope)))
            {
                return AnalysedText.unavailable(null);
            }
            if (text == null)
            {
                return AnalysedText.absent(AnalysedText.Origin.SERVER);
            }
            cache.storeText(scope, analysis, serverPath, text);
            return AnalysedText.present(text, AnalysedText.Origin.SERVER);
        }
        catch (SonarServerException e)
        {
            Interruption.rethrow(e);
            return AnalysedText.unavailable(e.getKind());
        }
    }

    /** Returns {@code null} when the last analysis has no such file. */
    private String readSource(String serverPath, boolean mayBeAbsent) throws SonarServerException
    {
        try
        {
            return client.source(scope, serverPath);
        }
        catch (SonarServerException e)
        {
            if (e.getKind() == FailureKind.NOT_FOUND && mayBeAbsent && isScopeThere())
            {
                return null;
            }
            throw e;
        }
    }

    /** "Not found" is also the answer when the project, the branch or the merge request is gone. */
    private boolean isScopeThere() throws SonarServerException
    {
        try
        {
            scopeExists = scopeExists || client.exists(scope);
            return scopeExists;
        }
        catch (SonarServerException e)
        {
            Interruption.rethrow(e);
            return false;
        }
    }

    private static String join(String prefix, String path)
    {
        return prefix.isEmpty() || prefix.endsWith("/") ? prefix + path : prefix + '/' + path; //$NON-NLS-1$
    }
}
