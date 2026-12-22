/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;

import javax.net.ssl.SSLSession;

/**
 * An answer that came after a redirect.
 *
 * @param <T> the type of the body
 * @param answer the answer itself, not {@code null}
 * @param previous the redirect before it, not {@code null}
 */
record FollowedResponse<T>(HttpResponse<T> answer, HttpResponse<T> previous) implements HttpResponse<T>
{
    @Override
    public int statusCode()
    {
        return answer.statusCode();
    }

    @Override
    public HttpRequest request()
    {
        return answer.request();
    }

    @Override
    public Optional<HttpResponse<T>> previousResponse()
    {
        return Optional.of(previous);
    }

    @Override
    public HttpHeaders headers()
    {
        return answer.headers();
    }

    @Override
    public T body()
    {
        return answer.body();
    }

    @Override
    public Optional<SSLSession> sslSession()
    {
        return answer.sslSession();
    }

    @Override
    public URI uri()
    {
        return answer.uri();
    }

    @Override
    public HttpClient.Version version()
    {
        return answer.version();
    }
}
