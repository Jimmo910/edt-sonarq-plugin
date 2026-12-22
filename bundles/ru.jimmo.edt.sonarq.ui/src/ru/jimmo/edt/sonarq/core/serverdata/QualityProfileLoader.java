/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.ProfileInfo;
import ru.jimmo.edt.sonarq.core.model.RulesPage;

/** Loads the quality profile a project uses for BSL. */
public final class QualityProfileLoader
{
    private static final String KEY = "key"; //$NON-NLS-1$

    private static final String NAME = "name"; //$NON-NLS-1$

    private static final String UPDATED = "rulesUpdatedAt"; //$NON-NLS-1$

    private static final String PAGES = "pages"; //$NON-NLS-1$

    private final IServerDataClient client;

    private final ServerDataCache cache;

    /**
     * @param client the client, not {@code null}
     * @param cache where the profile is kept, not {@code null}
     */
    public QualityProfileLoader(IServerDataClient client, ServerDataCache cache)
    {
        this.client = Objects.requireNonNull(client);
        this.cache = Objects.requireNonNull(cache);
    }

    /**
     * Loads the profile. The rules are requested only when they changed since they were cached. Performs network
     * requests, so it must not run on the UI thread.
     *
     * @param projectKey the project key, not {@code null}
     * @param monitor stops the loading when cancelled, not {@code null}
     * @return the profile, empty when the project has none for BSL
     * @throws SonarServerException if a request fails or the list of rules changed while it was read
     * @throws OperationCanceledException if the monitor was cancelled
     */
    public Optional<QualityProfile> load(String projectKey, IProgressMonitor monitor) throws SonarServerException
    {
        return RequestCancellation.callWith(monitor, () -> loadNow(projectKey));
    }

    /**
     * Returns the profile loaded last, for a start without the network.
     *
     * @param projectKey the project key, not {@code null}
     * @return the profile, empty when none was loaded
     */
    public Optional<QualityProfile> cached(String projectKey)
    {
        return cached(cache, projectKey);
    }

    /**
     * Returns the profile loaded last, without a connection.
     *
     * @param cache where the profile is kept, not {@code null}
     * @param projectKey the project key, not {@code null}
     * @return the profile, empty when none was loaded
     */
    public static Optional<QualityProfile> cached(ServerDataCache cache, String projectKey)
    {
        return cache.profile(projectKey).flatMap(QualityProfileLoader::read);
    }

    private Optional<QualityProfile> loadNow(String projectKey) throws SonarServerException
    {
        Optional<ProfileInfo> found = client.bslProfile(projectKey);
        if (found.isEmpty())
        {
            return Optional.empty();
        }
        ProfileInfo info = found.get();
        Optional<QualityProfile> known = cached(projectKey).filter(profile -> isCurrent(profile, info));
        if (known.isPresent())
        {
            return known;
        }
        QualityProfile profile =
            new QualityProfile(info.key(), info.name(), info.rulesUpdatedAt(), readRules(info.key()));
        cache.storeProfile(projectKey, write(profile));
        return Optional.of(profile);
    }

    private static boolean isCurrent(QualityProfile profile, ProfileInfo info)
    {
        return profile.key().equals(info.key()) && !info.rulesUpdatedAt().isEmpty()
            && profile.rulesUpdatedAt().equals(info.rulesUpdatedAt());
    }

    private List<String> readRules(String profileKey) throws SonarServerException
    {
        List<String> pages = new ArrayList<>();
        int rules = 0;
        int total;
        do
        {
            RulesPage page = client.activeRules(profileKey, pages.size() + 1);
            total = page.total();
            pages.add(page.json());
            rules += page.rules();
            if (page.rules() == 0 && rules < total)
            {
                throw new SonarServerException(FailureKind.OTHER,
                    "The list of rules ended too early", null); //$NON-NLS-1$
            }
        }
        while (rules < total);
        return pages;
    }

    private static String write(QualityProfile profile)
    {
        JsonObject root = new JsonObject();
        root.addProperty(KEY, profile.key());
        root.addProperty(NAME, profile.name());
        root.addProperty(UPDATED, profile.rulesUpdatedAt());
        JsonArray pages = new JsonArray();
        profile.pages().forEach(pages::add);
        root.add(PAGES, pages);
        return root.toString();
    }

    private static Optional<QualityProfile> read(String json)
    {
        try
        {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            List<String> pages = new ArrayList<>();
            for (JsonElement page : root.getAsJsonArray(PAGES))
            {
                pages.add(page.getAsString());
            }
            return Optional.of(new QualityProfile(root.get(KEY).getAsString(), root.get(NAME).getAsString(),
                root.get(UPDATED).getAsString(), pages));
        }
        catch (RuntimeException e)
        {
            // Gson has a different unchecked exception for each defect.
            return Optional.empty();
        }
    }
}
