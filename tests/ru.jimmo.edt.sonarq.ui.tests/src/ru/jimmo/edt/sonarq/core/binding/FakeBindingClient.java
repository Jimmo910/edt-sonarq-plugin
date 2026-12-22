/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.client.IBindingClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AlmBinding;
import ru.jimmo.edt.sonarq.core.model.ComponentInfo;
import ru.jimmo.edt.sonarq.core.model.ResultPage;

/** A server in memory. Its search is fuzzy: every project is found by every name unless told otherwise. */
public final class FakeBindingClient implements IBindingClient
{
    private final Map<String, ComponentInfo> projects = new LinkedHashMap<>();

    private final Map<String, List<String>> files = new HashMap<>();

    private final Map<String, String> repositories = new HashMap<>();

    private final Map<String, List<String>> hiddenFrom = new HashMap<>();

    /** The page size of the project search. */
    public int pageSize = 500;

    /** The searched names, one entry per request. */
    public final List<String> searches = new ArrayList<>();

    /** The keys whose binding was asked for. */
    public final List<String> bindingRequests = new ArrayList<>();

    /** Adds a project with its files. */
    public FakeBindingClient project(String key, String name, String... paths)
    {
        projects.put(key, new ComponentInfo(key, name));
        files.put(key, List.of(paths));
        return this;
    }

    /** Lets the server report the repository of a project; for the others the binding is unknown. */
    public FakeBindingClient bound(String key, String repositoryUrl)
    {
        repositories.put(key, repositoryUrl);
        return this;
    }

    /** Makes a search by a name return only the projects with the given keys. */
    public FakeBindingClient only(String searchedName, String... keys)
    {
        hiddenFrom.put(searchedName, List.of(keys));
        return this;
    }

    @Override
    public ResultPage<ComponentInfo> searchProjectsPage(String name, int page)
    {
        searches.add(name);
        List<String> keys = hiddenFrom.getOrDefault(name, List.copyOf(projects.keySet()));
        return page(keys.stream().map(projects::get).toList(), page, pageSize);
    }

    @Override
    public Optional<AlmBinding> projectBinding(String projectKey)
    {
        bindingRequests.add(projectKey);
        return Optional.ofNullable(repositories.get(projectKey)).map(url -> new AlmBinding("gitlab", "96", url));
    }

    @Override
    public ResultPage<String> projectFilesPage(String projectKey, int page) throws SonarServerException
    {
        if (!files.containsKey(projectKey))
        {
            throw new SonarServerException(404, "no project");
        }
        return page(files.get(projectKey), page, 500);
    }

    private static <T> ResultPage<T> page(List<T> all, int page, int size)
    {
        int from = Math.min(all.size(), (page - 1) * size);
        return new ResultPage<>(all.subList(from, Math.min(all.size(), from + size)), page, size, all.size());
    }
}
