/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reduces the address of a git repository to its {@code group/sub/repo} path, which is the same for the SSH
 * and the web address of one repository although their hosts and ports may differ.
 */
public final class RemotePath
{
    /** {@code scheme://[user@]host[:port]/path}. */
    private static final Pattern URL = Pattern.compile("([A-Za-z][A-Za-z0-9+.-]*)://[^/]*/(.*)"); //$NON-NLS-1$

    /** {@code [user@]host:path}; a single letter before the colon is a Windows drive. */
    private static final Pattern SCP = Pattern.compile("(?:[^@/\\\\:]+@)?[^@/\\\\:]{2,}:(?!//)(.*)"); //$NON-NLS-1$

    private static final String GIT_SUFFIX = ".git"; //$NON-NLS-1$

    private RemotePath()
    {
    }

    /**
     * Extracts the repository path from an address.
     *
     * @param url the address in the {@code scheme://} or the {@code user@host:path} form, not {@code null}
     * @return the path without leading and trailing slashes and without {@code .git}, or empty for a local
     *     path or an address without a repository path
     */
    public static Optional<String> of(String url)
    {
        String trimmed = url.trim();
        Matcher matcher = URL.matcher(trimmed);
        if (matcher.matches())
        {
            return "file".equalsIgnoreCase(matcher.group(1)) //$NON-NLS-1$
                ? Optional.empty() : clean(decode(matcher.group(2)));
        }
        matcher = SCP.matcher(trimmed);
        return matcher.matches() ? clean(matcher.group(1)) : Optional.empty();
    }

    private static Optional<String> clean(String raw)
    {
        String path = stripSlashes(raw);
        if (path.endsWith(GIT_SUFFIX))
        {
            path = stripSlashes(path.substring(0, path.length() - GIT_SUFFIX.length()));
        }
        return path.isEmpty() ? Optional.empty() : Optional.of(path);
    }

    private static String stripSlashes(String path)
    {
        int start = 0;
        int end = path.length();
        while (start < end && path.charAt(start) == '/')
        {
            start++;
        }
        while (end > start && path.charAt(end - 1) == '/')
        {
            end--;
        }
        return path.substring(start, end);
    }

    private static String decode(String path)
    {
        try
        {
            // URLDecoder is made for forms, where a plus means a space; in a path it is a plus.
            return URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8); //$NON-NLS-1$ //$NON-NLS-2$
        }
        catch (IllegalArgumentException e)
        {
            return path;
        }
    }
}
