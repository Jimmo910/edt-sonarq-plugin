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
 * The address of a git repository without what differs between its SSH and web forms: the scheme, the user
 * and the port.
 *
 * @param host the host name, not {@code null}
 * @param path the {@code group/sub/repo} path, not {@code null}
 */
public record RemoteAddress(String host, String path)
{
    /** {@code scheme://[user@]host[:port]/path}. */
    private static final Pattern URL =
        Pattern.compile("([A-Za-z][A-Za-z0-9+.-]*)://(?:[^/]*@)?([^/@]*?)(?::\\d*)?/(.*)"); //$NON-NLS-1$

    /** {@code [user@]host:path}; a single letter before the colon is a Windows drive. */
    private static final Pattern SCP =
        Pattern.compile("(?:[^@/\\\\:]+@)?([^@/\\\\:]{2,}):(?!//)(.*)"); //$NON-NLS-1$

    private static final String GIT_SUFFIX = ".git"; //$NON-NLS-1$

    /**
     * Reads an address.
     *
     * @param url the address in the {@code scheme://} or the {@code user@host:path} form, not {@code null}
     * @return the address, its path without outer slashes and {@code .git}, or empty for a local path or an
     *     address without a repository path
     */
    public static Optional<RemoteAddress> of(String url)
    {
        String trimmed = url.trim();
        Matcher matcher = URL.matcher(trimmed);
        if (matcher.matches())
        {
            String host = matcher.group(2);
            return "file".equalsIgnoreCase(matcher.group(1)) //$NON-NLS-1$
                ? Optional.empty() : clean(decode(matcher.group(3))).map(path -> new RemoteAddress(host, path));
        }
        matcher = SCP.matcher(trimmed);
        if (matcher.matches())
        {
            String host = matcher.group(1);
            return clean(matcher.group(2)).map(path -> new RemoteAddress(host, path));
        }
        return Optional.empty();
    }

    /**
     * Compares the paths; their letter case does not matter on git servers.
     *
     * @param other the other address, not {@code null}
     * @return {@code true} when the paths are the same
     */
    boolean hasSamePath(RemoteAddress other)
    {
        return path.equalsIgnoreCase(other.path);
    }

    /**
     * Compares the host names. The SSH and the web address of one server may have different ones.
     *
     * @param other the other address, not {@code null}
     * @return {@code true} when the hosts are the same
     */
    boolean hasSameHost(RemoteAddress other)
    {
        return host.equalsIgnoreCase(other.host);
    }

    /**
     * Tells whether one path is the other one after a context path, which a web address may have and an SSH
     * address lacks.
     *
     * @param other the other address, not {@code null}
     * @return {@code true} when the paths differ only by leading elements
     */
    boolean differsByContextPath(RemoteAddress other)
    {
        return endsWithPath(path, other.path) || endsWithPath(other.path, path);
    }

    private static boolean endsWithPath(String path, String tail)
    {
        String suffix = '/' + tail;
        return path.regionMatches(true, path.length() - suffix.length(), suffix, 0, suffix.length());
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
