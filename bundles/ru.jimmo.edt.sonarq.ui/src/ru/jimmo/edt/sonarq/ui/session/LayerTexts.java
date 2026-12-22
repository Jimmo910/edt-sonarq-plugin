/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.mapping.ComponentPathMapper;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.scope.LocalChange;
import ru.jimmo.edt.sonarq.core.serverdata.AnalysedText;
import ru.jimmo.edt.sonarq.core.serverdata.AnalysedTextSource;
import ru.jimmo.edt.sonarq.core.serverdata.LoadedLayer;
import ru.jimmo.edt.sonarq.core.serverdata.ServerDataCache;
import ru.jimmo.edt.sonarq.core.state.IssueMapping;

/** One accepted list of the server and the texts of the analysis it belongs to. */
final class LayerTexts
{
    private final LoadedLayer layer;

    private final IssueMapping mapping;

    private final ServerAccess server;

    private final String serverUrl;

    private final ServerDataCache cache;

    private final Path folder;

    private final Map<String, List<SonarIssue>> issues = new HashMap<>();

    /** Lazy, because a list from the cache may be shown before the token is read. Guarded by {@code this}. */
    private AnalysedTextSource source;

    /**
     * @param layer the list, loaded, not {@code null}
     * @param mapping how files are called on the server, not {@code null}
     * @param server the server, not {@code null}
     * @param serverUrl the address the list came from, not {@code null}
     * @param cache its cache, not {@code null}
     * @param folder the folder of the workspace project, not {@code null}
     */
    LayerTexts(LoadedLayer layer, IssueMapping mapping, ServerAccess server, String serverUrl, ServerDataCache cache,
        Path folder)
    {
        this.layer = layer;
        this.mapping = mapping;
        this.server = server;
        this.serverUrl = serverUrl;
        this.cache = cache;
        this.folder = folder;
        for (SonarIssue issue : layer.issues().issues())
        {
            ComponentPathMapper.toProjectRelativePath(issue.componentKey(), mapping.projectKey(),
                mapping.pathPrefix()).ifPresent(path -> issues.computeIfAbsent(path, key -> new ArrayList<>())
                    .add(issue));
        }
    }

    /**
     * @return the identity of the analysis, or {@code null} when it is not known
     */
    String analysisId()
    {
        return layer.issues().analysisId();
    }

    /**
     * Reads a file as the analysis saw it. A renamed file is looked for at both paths, because nobody knows whether
     * the analysis already has the new one. Slow.
     *
     * @param path the current path, not {@code null}
     * @param change how the file was changed, or {@code null} when it was not
     * @param monitor cancels the work, not {@code null}
     * @return the text, never {@code null}
     * @throws SonarServerException if the thread was interrupted
     */
    OldText read(String path, LocalChange change, IProgressMonitor monitor) throws SonarServerException
    {
        AnalysedTextSource texts = source();
        if (texts == null)
        {
            return new OldText(path, AnalysedText.State.UNAVAILABLE, null);
        }
        AnalysedText current = texts.read(path, issuesAt(path), monitor);
        if (current.state() == AnalysedText.State.ABSENT && change != null
            && change.kind() == LocalChange.Kind.RENAMED)
        {
            AnalysedText old = texts.read(change.oldPath(), issuesAt(change.oldPath()), monitor);
            if (old.state() != AnalysedText.State.ABSENT)
            {
                return new OldText(change.oldPath(), old.state(), old.text());
            }
        }
        return new OldText(path, current.state(), current.text());
    }

    private List<SonarIssue> issuesAt(String path)
    {
        return issues.getOrDefault(path, List.of());
    }

    private synchronized AnalysedTextSource source()
    {
        if (source == null)
        {
            Optional<SonarConnection> connection = server.connection();
            if (connection.isEmpty() || !connection.get().baseUrl().equals(serverUrl))
            {
                return null;
            }
            source = new AnalysedTextSource(server.client(connection.get()), cache,
                RepositoryFacts.read(folder).orElse(null), mapping, layer.scope(), layer.analysis());
        }
        return source;
    }

    /**
     * A file as an analysis saw it.
     *
     * @param path its path at that revision, not {@code null}
     * @param state whether there is a text, not {@code null}
     * @param text the text, not {@code null} only when it is present
     */
    record OldText(String path, AnalysedText.State state, SourceText text)
    {
    }
}
