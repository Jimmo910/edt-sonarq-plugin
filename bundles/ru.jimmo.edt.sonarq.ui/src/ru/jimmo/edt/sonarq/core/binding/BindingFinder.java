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

    /** What the server says about the repository of a project. */
    private enum Ownership
    {
        /** The same host and path. */
        SAME,
        /** The same path on another host: possibly the web address of the same server. */
        SAME_PATH,
        /** Another repository. */
        OTHER,
        /** Nothing certain. */
        UNKNOWN
    }

    /** How an exact match is related to the repository, the best first. */
    private enum Match
    {
        OWNED, SAME_PATH, SAME_NAME, FOREIGN
    }

    /** One search with everything learned so far. */
    private final class Search
    {
        private final PrefixChecker prefixChecker;

        private final List<RemoteAddress> remotes;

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
            remotes = repository.map(RepositoryFacts::remotes).orElse(List.of());
            remotePaths = repository.map(RepositoryFacts::remotePaths).orElse(List.of());
            repository.ifPresent(facts -> names.addAll(facts.repositoryNames()));
            names.add(projectName);
        }

        private BindingProposal run() throws SonarServerException
        {
            ComponentInfo suggested = null;
            for (String name : names)
            {
                if (name.length() >= MIN_NAME_LENGTH)
                {
                    collect(name);
                    Optional<BindingProposal> decision = decide();
                    if (decision.isPresent() && decision.get().isUsable())
                    {
                        return decision.get();
                    }
                    if (suggested == null && decision.isPresent())
                    {
                        // The next name may still bring a project with better evidence.
                        suggested = found.get(decision.get().projectKey());
                    }
                }
            }
            if (suggested != null && !hasRepositoryMatch())
            {
                return proposal(BindingConfidence.LIKELY, BindingEvidence.NAME, suggested);
            }
            BindingConfidence confidence = found.isEmpty() ? BindingConfidence.NONE : BindingConfidence.AMBIGUOUS;
            return BindingProposal.undecided(confidence, candidates(""), searchedNames); //$NON-NLS-1$
        }

        /** Tells whether some projects have better evidence than a name, although none of them could be chosen. */
        private boolean hasRepositoryMatch() throws SonarServerException
        {
            for (ComponentInfo project : found.values())
            {
                if (rank(project) <= Match.SAME_PATH.ordinal())
                {
                    return true;
                }
            }
            return false;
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
            if (!complete || exact.isEmpty() || exact.size() > MAX_EXACT_MATCHES)
            {
                return Optional.empty();
            }
            List<ComponentInfo> owned = new ArrayList<>();
            List<ComponentInfo> samePath = new ArrayList<>();
            List<ComponentInfo> sameName = new ArrayList<>();
            for (ComponentInfo project : exact)
            {
                switch (match(project))
                {
                    case OWNED -> owned.add(project);
                    case SAME_PATH -> samePath.add(project);
                    case SAME_NAME -> sameName.add(project);
                    default ->
                    {
                        // Belongs to another repository.
                    }
                }
            }
            if (!owned.isEmpty())
            {
                return decideByOwnership(owned);
            }
            return samePath.isEmpty() ? decideBySingle(BindingEvidence.NAME, sameName)
                : decideBySingle(BindingEvidence.KEY_PATH, samePath);
        }

        private Match match(ComponentInfo project) throws SonarServerException
        {
            Ownership ownership = ownership(project.key());
            if (ownership == Ownership.SAME)
            {
                return Match.OWNED;
            }
            ProjectKeyOrigin origin = keyOrigin(project);
            if (ownership == Ownership.SAME_PATH
                || ownership == Ownership.UNKNOWN && origin == ProjectKeyOrigin.THIS_REPOSITORY)
            {
                return Match.SAME_PATH;
            }
            return ownership == Ownership.OTHER || origin == ProjectKeyOrigin.OTHER_REPOSITORY
                ? Match.FOREIGN : Match.SAME_NAME;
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
                return Optional.of(
                    proposal(BindingConfidence.CONFIRMED, BindingEvidence.REPOSITORY_ADDRESS, matching.get(0)));
            }
            // A project that has not been analyzed yet has no files that could speak against it.
            if (owned.size() == 1
                && prefixCheck(owned.get(0).key()).outcome() == PrefixCheck.Outcome.NO_FILES)
            {
                return Optional.of(
                    proposal(BindingConfidence.CONFIRMED, BindingEvidence.REPOSITORY_ADDRESS, owned.get(0)));
            }
            return Optional.empty();
        }

        private Optional<BindingProposal> decideBySingle(BindingEvidence evidence, List<ComponentInfo> projects)
            throws SonarServerException
        {
            return projects.size() == 1 && prefixCheck(projects.get(0).key()).passed()
                ? Optional.of(proposal(BindingConfidence.LIKELY, evidence, projects.get(0))) : Optional.empty();
        }

        private BindingProposal proposal(BindingConfidence confidence, BindingEvidence evidence,
            ComponentInfo project) throws SonarServerException
        {
            return new BindingProposal(confidence, evidence, project.key(), project.name(),
                prefixCheck(project.key()), candidates(project.key()), searchedNames);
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
            Optional<RemoteAddress> bound =
                client.projectBinding(key).map(AlmBinding::repositoryUrl).flatMap(RemoteAddress::of);
            return bound.isEmpty() ? Ownership.UNKNOWN : compareWithRemotes(bound.get());
        }

        private Ownership compareWithRemotes(RemoteAddress bound)
        {
            if (remotes.stream().anyMatch(remote -> remote.hasSamePath(bound) && remote.hasSameHost(bound)))
            {
                return Ownership.SAME;
            }
            if (remotes.stream().anyMatch(remote -> remote.hasSamePath(bound)))
            {
                return Ownership.SAME_PATH;
            }
            return remotes.stream().anyMatch(remote -> remote.differsByContextPath(bound))
                ? Ownership.UNKNOWN : Ownership.OTHER;
        }

        /**
         * Lists everything found. The order of the server means nothing: the chosen project comes first, then
         * the exact matches from the best to those of other repositories, then similar names.
         */
        private List<BindingCandidate> candidates(String chosenKey) throws SonarServerException
        {
            Map<String, Integer> ranks = new HashMap<>();
            for (ComponentInfo project : found.values())
            {
                ranks.put(project.key(), project.key().equals(chosenKey) ? -1 : rank(project));
            }
            return found.values().stream()
                .sorted(Comparator.comparing((ComponentInfo project) -> ranks.get(project.key()))
                    .thenComparing(ComponentInfo::name, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(ComponentInfo::key))
                .map(project -> new BindingCandidate(project.key(), project.name(), isExact(project)))
                .toList();
        }

        private int rank(ComponentInfo project) throws SonarServerException
        {
            if (!isExact(project))
            {
                return Match.values().length;
            }
            if (ownerships.containsKey(project.key()))
            {
                return match(project).ordinal();
            }
            // Too many or incomplete matches were not checked one by one; sorting is not worth the requests.
            return keyOrigin(project) == ProjectKeyOrigin.THIS_REPOSITORY
                ? Match.SAME_PATH.ordinal() : Match.SAME_NAME.ordinal();
        }
    }
}
