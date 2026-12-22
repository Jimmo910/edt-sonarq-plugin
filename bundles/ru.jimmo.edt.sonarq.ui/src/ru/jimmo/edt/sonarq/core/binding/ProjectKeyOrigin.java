/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a project key tells about the repository the project was imported from. For an imported project
 * SonarQube generates the key {@code group_sub_repo_<random>} from the repository path.
 */
enum ProjectKeyOrigin
{
    /** The key was generated from the path of this repository. */
    THIS_REPOSITORY,
    /** The key was generated from the path of a repository with the same name in another group. */
    OTHER_REPOSITORY,
    /** The key does not tell. */
    UNKNOWN;

    /** The random part: 20 characters of URL-safe Base64, or a UUID in newer versions. */
    private static final String RANDOM =
        "[A-Za-z0-9_-]{20}|[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"; //$NON-NLS-1$

    private static final Pattern GENERATED = Pattern.compile("(.+)_(?:" + RANDOM + ')'); //$NON-NLS-1$

    /**
     * Compares a project key with the paths of the remotes.
     *
     * @param key the project key, not {@code null}
     * @param nameMatches whether the project name is the repository name; then a random part of an unusual
     *     form is accepted too. Without it {@code group_trade_old} would pass for {@code group/trade}.
     * @param remotePaths the {@code group/sub/repo} paths, not {@code null}
     * @return the origin, never {@code null}
     */
    static ProjectKeyOrigin of(String key, boolean nameMatches, List<String> remotePaths)
    {
        String lowerKey = key.toLowerCase(Locale.ROOT);
        Matcher generated = GENERATED.matcher(key);
        String keyPath = generated.matches() ? generated.group(1).toLowerCase(Locale.ROOT) : ""; //$NON-NLS-1$
        boolean sameNameElsewhere = false;
        for (String remotePath : remotePaths)
        {
            String path = remotePath.toLowerCase(Locale.ROOT).replace('/', '_');
            if (path.equals(keyPath) || nameMatches && hasPlainSuffix(lowerKey, path))
            {
                return THIS_REPOSITORY;
            }
            String name = remotePath.substring(remotePath.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            // A web address may have a context path before the group, which the key does not contain.
            sameNameElsewhere |= keyPath.endsWith('_' + name) && !path.endsWith('_' + keyPath);
        }
        return sameNameElsewhere ? OTHER_REPOSITORY : UNKNOWN;
    }

    private static boolean hasPlainSuffix(String key, String path)
    {
        return key.startsWith(path + '_') && key.length() > path.length() + 1
            && key.indexOf('_', path.length() + 1) < 0;
    }
}
