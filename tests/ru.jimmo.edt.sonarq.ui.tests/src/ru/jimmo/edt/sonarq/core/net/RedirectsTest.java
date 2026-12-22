/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.sun.net.httpserver.Headers;

import ru.jimmo.edt.sonarq.core.client.StubSonarServer;

/** Tests for {@link Redirects} and for the way both kinds of connections of {@link Network} follow them. */
public class RedirectsTest
{
    private static final long TIMEOUT = 60_000;

    private static final URI HTTPS = URI.create("https://sonar.example.com/api");

    private static final URI HTTP = URI.create("http://sonar.example.com/api");

    /** The headers the last address got. */
    private final List<Headers> received = new CopyOnWriteArrayList<>();

    private StubSonarServer server;

    private TestProxy proxy;

    /** Only this host is behind the proxy. */
    private final Network network = new Network(uri -> "behind.example.com".equals(uri.getHost())
        ? proxy.route("user", "pr0xy-s3cret") : ProxyRoute.DIRECT, () -> "", Set::of);

    private HttpClient client;

    @Before
    public void setUp() throws IOException
    {
        server = new StubSonarServer();
        server.on("/end", exchange ->
        {
            received.add(exchange.getRequestHeaders());
            StubSonarServer.answer(exchange, 200, "end");
        });
        proxy = new TestProxy().host("behind.example.com", URI.create(server.url()).getPort());
        client = network.newHttpClient(Duration.ofSeconds(10), HttpClient.Redirect.NORMAL);
    }

    @After
    public void tearDown() throws IOException
    {
        client.shutdownNow();
        proxy.close();
        server.close();
    }

    private void redirect(String path, String location)
    {
        server.on(path, exchange ->
        {
            exchange.getResponseHeaders().add("Location", location);
            StubSonarServer.answer(exchange, 302, "moved");
        });
    }

    private HttpResponse<String> get(String address) throws IOException, InterruptedException
    {
        return client.send(HttpRequest.newBuilder(URI.create(address)).header("Authorization", "Bearer t0ken").build(),
            HttpResponse.BodyHandlers.ofString());
    }

    private String download(String address) throws IOException
    {
        try (InputStream in = network.open(address))
        {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void assertNoSecrets()
    {
        assertFalse(received.isEmpty());
        for (Headers headers : received)
        {
            assertFalse(headers.containsKey("Authorization"));
            assertFalse(headers.containsKey("Proxy-Authorization"));
        }
    }

    @Test(timeout = TIMEOUT)
    public void aRedirectLeavesTheProxy() throws Exception
    {
        redirect("/start", server.url() + "/end");
        HttpResponse<String> response = get("http://behind.example.com/start");
        assertEquals("end", response.body());
        assertEquals(302, response.previousResponse().orElseThrow().statusCode());
        assertEquals("only the first address is behind the proxy", 1, proxy.requests().size());
        assertEquals("end", download("http://behind.example.com/start"));
        assertEquals(2, proxy.requests().size());
        assertNoSecrets();
    }

    @Test(timeout = TIMEOUT)
    public void aRedirectEntersTheProxy() throws Exception
    {
        proxy.protect("user", "pr0xy-s3cret");
        redirect("/start", "http://behind.example.com/end");
        assertEquals("end", get(server.url() + "/start").body());
        assertEquals(1, proxy.requests().size());
        assertEquals("end", download(server.url() + "/start"));
        assertNoSecrets();
    }

    @Test(timeout = TIMEOUT)
    public void theTokenStaysWithItsServer() throws Exception
    {
        redirect("/start", "/end");
        assertEquals("end", get(server.url() + "/start").body());
        assertEquals("Bearer t0ken", received.get(0).getFirst("Authorization"));
    }

    @Test(timeout = TIMEOUT)
    public void anEndlessRedirectIsGivenUp() throws Exception
    {
        redirect("/loop", "/loop");
        assertEquals(302, get(server.url() + "/loop").statusCode());
        assertEquals("the first request and four redirects", 5, server.requests().size());
        assertThrows(IOException.class, () -> download(server.url() + "/loop"));
        assertEquals("the first request and twenty redirects", 5 + 21, server.requests().size());
    }

    @Test
    public void nothingGoesFromHttpsToHttp()
    {
        assertFalse(Redirects.isAllowed(HttpClient.Redirect.NORMAL, HTTPS, HTTP));
        assertTrue(Redirects.isAllowed(HttpClient.Redirect.NORMAL, HTTP, HTTPS));
        assertTrue(Redirects.isAllowed(HttpClient.Redirect.NORMAL, HTTP, HTTP));
        assertFalse(Redirects.isAllowed(HttpClient.Redirect.NEVER, HTTP, HTTP));
        assertFalse(Redirects.isAllowed(HttpClient.Redirect.NORMAL, HTTPS, URI.create("file:///etc/passwd")));
    }

    @Test
    public void theMethodFollowsTheStatus()
    {
        HttpRequest post = HttpRequest.newBuilder(HTTP).header("Accept", "text/plain")
            .POST(HttpRequest.BodyPublishers.ofString("body")).build();
        assertEquals("GET", Redirects.follow(post, 302, HTTPS).method());
        assertEquals("GET", Redirects.follow(post, 303, HTTPS).method());
        HttpRequest kept = Redirects.follow(post, 307, HTTPS);
        assertEquals("POST", kept.method());
        assertEquals(HTTPS, kept.uri());
        assertEquals("text/plain", kept.headers().firstValue("Accept").orElseThrow());
        assertEquals(4, kept.bodyPublisher().orElseThrow().contentLength());
    }
}
