/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.util.Locale;
import java.util.Set;

/**
 * The rules for redirects. The plug-in follows them itself, because Java would keep the proxy of the first address.
 */
public final class Redirects
{
    /** The headers that prove who the user is; they are for the server they were meant for only. */
    private static final Set<String> CREDENTIALS = Set.of("authorization", "cookie"); //$NON-NLS-1$ //$NON-NLS-2$

    private static final Set<Integer> STATUSES = Set.of(301, 302, 303, 307, 308);

    private static final int SEE_OTHER = 303;

    /** From here on the method of a request stays. */
    private static final int TEMPORARY_REDIRECT = 307;

    private Redirects()
    {
    }

    /**
     * Tells whether a redirect leads to another server, so that credentials must not go there. The authorities are
     * compared as text, so an added default port or another letter case is enough.
     *
     * @param requested the requested address, not {@code null}
     * @param target the address redirected to, not {@code null}
     * @return {@code true} if the scheme or the raw authority differs
     */
    public static boolean leaveOrigin(URI requested, URI target)
    {
        return !requested.getScheme().equalsIgnoreCase(target.getScheme())
            || !requested.getRawAuthority().equals(target.getRawAuthority());
    }

    static boolean isRedirect(int status)
    {
        return STATUSES.contains(status);
    }

    /**
     * Finds out where a redirect leads. The messages do not quote the address, which may have a secret.
     *
     * @param requested the requested address, not {@code null}
     * @param location the {@code Location} header, or {@code null}
     * @return the absolute address, never {@code null}
     * @throws IOException if there is none, or it is malformed
     */
    static URI target(URI requested, String location) throws IOException
    {
        if (location == null)
        {
            throw new IOException("Redirect without an address"); //$NON-NLS-1$
        }
        try
        {
            return requested.resolve(new URI(location));
        }
        catch (URISyntaxException e)
        {
            throw new IOException("Redirect to a malformed address", e); //$NON-NLS-1$
        }
    }

    /**
     * @param policy which redirects are followed, not {@code null}
     * @param requested the requested address, not {@code null}
     * @param target the address redirected to, not {@code null}
     * @return whether the redirect may be followed; from https to http only with {@link HttpClient.Redirect#ALWAYS}
     */
    static boolean isAllowed(HttpClient.Redirect policy, URI requested, URI target)
    {
        boolean secure = "https".equalsIgnoreCase(target.getScheme()); //$NON-NLS-1$
        boolean known = secure || "http".equalsIgnoreCase(target.getScheme()); //$NON-NLS-1$
        return target.getHost() != null && switch (policy)
        {
            case NEVER -> false;
            case NORMAL -> secure || known && requested.getScheme().equalsIgnoreCase(target.getScheme());
            case ALWAYS -> known;
        };
    }

    /**
     * Makes the request for the next address, with the same method and body as far as the status allows it.
     *
     * @param request the request that was redirected, not {@code null}
     * @param status the status of the answer
     * @param target the next address, not {@code null}
     * @return the request, never {@code null}
     */
    static HttpRequest follow(HttpRequest request, int status, URI target)
    {
        boolean leaves = leaveOrigin(request.uri(), target);
        HttpRequest.Builder next = HttpRequest
            .newBuilder(request, (name, _) -> !leaves || !CREDENTIALS.contains(name.toLowerCase(Locale.ROOT)))
            .uri(target);
        boolean post = "POST".equals(request.method()); //$NON-NLS-1$
        return (status == SEE_OTHER || post && status < TEMPORARY_REDIRECT ? next.GET() : next).build();
    }
}
