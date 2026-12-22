/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.client.IBindingClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AlmBinding;
import ru.jimmo.edt.sonarq.core.model.ComponentInfo;
import ru.jimmo.edt.sonarq.core.model.ResultPage;

/**
 * Finds the SonarQube project of an EDT project by its git repository and its name.
 *
 * <p>Reads git and calls the server, so it must not be used in the UI thread. The calls are cancelled through
 * {@link ru.jimmo.edt.sonarq.core.client.RequestCancellation}.
 */
public final class BindingFinder
{
    /** With 500 projects a page this is enough for any sensible name. */
    static final int MAX_SEARCH_PAGES = 4;

    /** Each exact match costs several requests; more of them than this means that the name says nothing. */
    static final int MAX_EXACT_MATCHES = 20;

    /** The server rejects a shorter search text. */
    private static final int MIN_NAME_LENGTH = 2;

    private final IBindingClient client;

    /**
     * Creates a finder.
     *
     * @param client the server client, not {@code null}
     */
    public BindingFinder(IBindingClient client)
    {
        this.client = client;
    }

    /**
     * Searches the server by the repository name and then by the EDT project name.
     *
     * @param projectFolder the EDT project folder, not {@code null}
     * @param projectName the EDT project name, not {@code null}
     * @return the result, never {@code null}
     * @throws SonarServerException if the server cannot be searched
     */
    public BindingProposal find(Path projectFolder, String projectName) throws SonarServerException
    {
        return new Search(RepositoryFacts.read(projectFolder), projectFolder, projectName).run();
    }

    /**
     * Computes and verifies the path prefix for a known SonarQube project.
     *
     * @param projectFolder the EDT project folder, not {@code null}
     * @param projectKey the SonarQube project key, not {@code null}
     * @return the result, never {@code null}
     * @throws SonarServerException if the files of the project cannot be listed
     */
    public PrefixCheck checkPrefix(Path projectFolder, String projectKey) throws SonarServerException
    {
        return newChecker(RepositoryFacts.read(projectFolder), projectFolder).check(projectKey);
    }

    private PrefixChecker newChecker(Optional<RepositoryFacts> repository, Path projectFolder)
    {
        return new PrefixChecker(client, projectFolder,
            repository.map(RepositoryFacts::prefix).orElse("")); //$NON-NLS-1$
    }

    /** Whether the server says that a project belongs to the repository. */
    private enum Ownership
    {
        SAME, OTHER, UNKNOWN
    }

    /** One search with everything learned so far. */
    private final class Search
    {
        private final PrefixChecker prefixChecker;

        private final List<String> remotePaths;

        private final Set<String> names = new LinkedHashSet<>();

        private final List<String> searchedNames = new ArrayList<>();

        private final Map<String, ComponentInfo> found = new LinkedHashMap<>();

        private final Map<String, Ownership> ownerships = new HashMap<>();

        private final Map<String, PrefixCheck> prefixChecks = new HashMap<>();

        /** Whether every result was read: only then is a single match known to be the only one. */
        private boolean complete = true;

        private Search(Optional<RepositoryFacts> repository, Path projectFolder, String projectName)
        {
            prefixChecker = newChecker(repository, projectFolder);
            remotePaths = repository.map(RepositoryFacts::remotePaths).orElse(List.of());
            repository.ifPresent(facts -> names.addAll(facts.repositoryNames()));
            names.add(projectName);
        }

        private BindingProposal run() throws SonarServerException
        {
            for (String name : names)
            {
                if (name.length() >= MIN_NAME_LENGTH)
                {
                    collect(name);
                    Optional<BindingProposal> decision = decide();
                    if (decision.isPresent())
                    {
                        return decision.get();
                    }
                }
            }
            BindingConfidence confidence = found.isEmpty() ? BindingConfidence.NONE : BindingConfidence.AMBIGUOUS;
            return BindingProposal.undecided(confidence, candidates(), searchedNames);
        }

        private void collect(String name) throws SonarServerException
        {
            searchedNames.add(name);
            boolean more = true;
            for (int page = 1; more && page <= MAX_SEARCH_PAGES; page++)
            {
                ResultPage<ComponentInfo> result = client.searchProjectsPage(name, page);
                result.items().forEach(project -> found.putIfAbsent(project.key(), project));
                more = result.hasNext();
            }
            complete &= !more;
        }

        private Optional<BindingProposal> decide() throws SonarServerException
        {
            List<ComponentInfo> exact = found.values().stream().filter(this::isExact).toList();
            if (exact.isEmpty() || exact.size() > MAX_EXACT_MATCHES)
            {
                return Optional.empty();
            }
            List<ComponentInfo> owned = new ArrayList<>();
            List<ComponentInfo> possible = new ArrayList<>();
            for (ComponentInfo project : exact)
            {
                Ownership ownership = ownership(project.key());
                if (ownership == Ownership.SAME)
                {
                    owned.add(project);
                }
                else if (ownership == Ownership.UNKNOWN && keyOrigin(project) != ProjectKeyOrigin.OTHER_REPOSITORY)
                {
                    possible.add(project);
                }
            }
            return owned.isEmpty() ? decideByName(possible) : decideByOwnership(owned);
        }

        /** One repository may have several SonarQube projects for its folders; the files tell them apart. */
        private Optional<BindingProposal> decideByOwnership(List<ComponentInfo> owned) throws SonarServerException
        {
            List<ComponentInfo> matching = new ArrayList<>();
            for (ComponentInfo project : owned)
            {
                if (prefixCheck(project.key()).passed())
                {
                    matching.add(project);
                }
            }
            if (matching.size() == 1)
            {
                return proposal(BindingConfidence.CONFIRMED, matching.get(0));
            }
            // A project that has not been analyzed yet has no files that could speak against it.
            if (owned.size() == 1
                && prefixCheck(owned.get(0).key()).outcome() == PrefixCheck.Outcome.NO_FILES)
            {
                return proposal(BindingConfidence.CONFIRMED, owned.get(0));
            }
            return Optional.empty();
        }

        private Optional<BindingProposal> decideByName(List<ComponentInfo> possible) throws SonarServerException
        {
            List<ComponentInfo> byKey = possible.stream()
                .filter(project -> keyOrigin(project) == ProjectKeyOrigin.THIS_REPOSITORY).toList();
            List<ComponentInfo> best = byKey.isEmpty() ? possible : byKey;
            if (complete && best.size() == 1 && prefixCheck(best.get(0).key()).passed())
            {
                return proposal(BindingConfidence.LIKELY, best.get(0));
            }
            return Optional.empty();
        }

        private Optional<BindingProposal> proposal(BindingConfidence confidence, ComponentInfo project)
            throws SonarServerException
        {
            return Optional.of(new BindingProposal(confidence, project.key(), project.name(),
                prefixCheck(project.key()), candidates(), searchedNames));
        }

        private boolean nameMatches(ComponentInfo project)
        {
            return searchedNames.stream().anyMatch(name -> name.equalsIgnoreCase(project.name()));
        }

        private boolean isExact(ComponentInfo project)
        {
            return nameMatches(project)
                || searchedNames.stream().anyMatch(name -> name.equalsIgnoreCase(project.key()))
                || keyOrigin(project) == ProjectKeyOrigin.THIS_REPOSITORY;
        }

        private ProjectKeyOrigin keyOrigin(ComponentInfo project)
        {
            return ProjectKeyOrigin.of(project.key(), nameMatches(project), remotePaths);
        }

        private PrefixCheck prefixCheck(String key) throws SonarServerException
        {
            PrefixCheck check = prefixChecks.get(key);
            if (check == null)
            {
                check = prefixChecker.check(key);
                prefixChecks.put(key, check);
            }
            return check;
        }

        private Ownership ownership(String key) throws SonarServerException
        {
            Ownership ownership = ownerships.get(key);
            if (ownership == null)
            {
                ownership = remotePaths.isEmpty() ? Ownership.UNKNOWN : askOwnership(key);
                ownerships.put(key, ownership);
            }
            return ownership;
        }

        private Ownership askOwnership(String key) throws SonarServerException
        {
            Optional<String> bound =
                client.projectBinding(key).map(AlmBinding::repositoryUrl).flatMap(RemotePath::of);
            if (bound.isEmpty())
            {
                return Ownership.UNKNOWN;
            }
            Ownership ownership = Ownership.OTHER;
            for (String remotePath : remotePaths)
            {
                if (remotePath.equalsIgnoreCase(bound.get()))
                {
                    return Ownership.SAME;
                }
                if (differsByContextPath(remotePath, bound.get()))
                {
                    ownership = Ownership.UNKNOWN;
                }
            }
            return ownership;
        }

        /** The web address of a git server may have a context path that its SSH address lacks. */
        private boolean differsByContextPath(String left, String right)
        {
            return endsWithPath(left, right) || endsWithPath(right, left);
        }

        private boolean endsWithPath(String path, String tail)
        {
            String suffix = '/' + tail;
            return path.regionMatches(true, path.length() - suffix.length(), suffix, 0, suffix.length());
        }

        /** The order of the server means nothing: matches by key first, then by name, then similar names. */
        private List<BindingCandidate> candidates()
        {
            return found.values().stream()
                .sorted(Comparator.comparingInt(this::rank)
                    .thenComparing(ComponentInfo::name, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(ComponentInfo::key))
                .map(project -> new BindingCandidate(project.key(), project.name(), isExact(project)))
                .toList();
        }

        private int rank(ComponentInfo project)
        {
            if (keyOrigin(project) == ProjectKeyOrigin.THIS_REPOSITORY)
            {
                return 0;
            }
            return isExact(project) ? 1 : 2;
        }
    }
}
