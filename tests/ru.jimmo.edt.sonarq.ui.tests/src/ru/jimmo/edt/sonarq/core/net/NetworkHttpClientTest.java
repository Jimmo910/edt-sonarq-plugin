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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.analysis.CiTriggerClient;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;

/** Tests that the end of a request, by the caller or by its timeout, also ends the preparation for it. */
public class NetworkHttpClientTest
{
    private static final long TIMEOUT = 60_000;

    private static final Duration LONG = Duration.ofSeconds(20);

    /** Counted down when somebody asks the slow settings. */
    private final CountDownLatch asked = new CountDownLatch(1);

    /** Counted down when the slow settings are interrupted. */
    private final CountDownLatch interrupted = new CountDownLatch(1);

    /** Lets the slow settings answer. */
    private final CountDownLatch release = new CountDownLatch(1);

    private StubSonarServer server;

    @Before
    public void setUp() throws IOException
    {
        server = new StubSonarServer();
        server.respond("/hello", 200, "hello");
    }

    @After
    public void tearDown()
    {
        release.countDown();
        server.close();
    }

    /** Waits for the release, whether interrupted or not, as native code or a dialog may. */
    private void hang()
    {
        asked.countDown();
        while (release.getCount() > 0)
        {
            try
            {
                release.await();
            }
            catch (InterruptedException e)
            {
                interrupted.countDown();
            }
        }
    }

    private Network withSlowSettings()
    {
        return new Network(_ ->
        {
            hang();
            return ProxyRoute.DIRECT;
        }, () -> "", Set::of);
    }

    private static HttpClient client(Network network)
    {
        return network.newHttpClient(Duration.ofSeconds(10), HttpClient.Redirect.NORMAL);
    }

    private HttpRequest.Builder request(String path)
    {
        return HttpRequest.newBuilder(URI.create(server.url() + path));
    }

    private static CompletableFuture<HttpResponse<Void>> send(HttpClient client, HttpRequest request)
    {
        return client.sendAsync(request, HttpResponse.BodyHandlers.discarding());
    }

    /** After this no thread is left that could send something. */
    private void assertEndsWithoutARequest(HttpClient client) throws InterruptedException
    {
        client.shutdown();
        assertFalse("the settings are still being read", client.isTerminated());
        assertFalse(client.awaitTermination(Duration.ofMillis(1)));
        release.countDown();
        assertTrue(client.awaitTermination(LONG));
        assertTrue(client.isTerminated());
        assertEquals(0, server.requests().size());
    }

    @Test(timeout = TIMEOUT)
    public void cancellingInterruptsThePreparation() throws Exception
    {
        HttpClient client = client(withSlowSettings());
        CompletableFuture<HttpResponse<Void>> answer = send(client, request("/hello").build());
        assertTrue(asked.await(20, TimeUnit.SECONDS));
        assertTrue(answer.cancel(true));
        assertTrue(interrupted.await(20, TimeUnit.SECONDS));
        assertEndsWithoutARequest(client);
    }

    @Test(timeout = TIMEOUT)
    public void shuttingDownInterruptsThePreparation() throws Exception
    {
        HttpClient client = client(withSlowSettings());
        CompletableFuture<HttpResponse<Void>> answer = send(client, request("/hello").build());
        assertTrue(asked.await(20, TimeUnit.SECONDS));
        client.shutdownNow();
        assertTrue(interrupted.await(20, TimeUnit.SECONDS));
        assertTrue(assertThrows(ExecutionException.class, answer::get).getCause() instanceof IOException);
        assertEndsWithoutARequest(client);
    }

    /** The certificates are read under a lock, so a request may also wait for another one. */
    @Test(timeout = TIMEOUT)
    public void shuttingDownInterruptsTheReadingOfTheCertificates() throws Exception
    {
        HttpClient client = client(new Network(_ -> ProxyRoute.DIRECT, () -> "", () ->
        {
            hang();
            return Set.of();
        }));
        send(client, request("/hello").build());
        assertTrue(asked.await(20, TimeUnit.SECONDS));
        send(client, request("/hello").build());
        client.shutdownNow();
        assertTrue(interrupted.await(20, TimeUnit.SECONDS));
        assertEndsWithoutARequest(client);
    }

    @Test(timeout = TIMEOUT)
    public void theTimeoutCoversThePreparation() throws Exception
    {
        HttpClient client = client(withSlowSettings());
        HttpRequest post = request("/hello").timeout(Duration.ofMillis(500))
            .POST(HttpRequest.BodyPublishers.noBody()).build();
        assertThrows(HttpTimeoutException.class, () -> client.send(post, HttpResponse.BodyHandlers.discarding()));
        assertTrue(asked.await(20, TimeUnit.SECONDS));
        assertTrue(interrupted.await(20, TimeUnit.SECONDS));
        assertEndsWithoutARequest(client);
    }

    /** One time for all addresses together, the settings for the second one included. */
    @Test(timeout = TIMEOUT)
    public void theTimeoutCoversTheRedirects() throws Exception
    {
        server.on("/moved", exchange ->
        {
            exchange.getResponseHeaders().add("Location", "/hello");
            StubSonarServer.answer(exchange, 302, "");
        });
        Network network = new Network(uri ->
        {
            if (uri.getPath().equals("/hello"))
            {
                hang();
            }
            return ProxyRoute.DIRECT;
        }, () -> "", Set::of);
        try (HttpClient client = client(network))
        {
            HttpRequest request = request("/moved").timeout(Duration.ofSeconds(2)).build();
            assertThrows(HttpTimeoutException.class,
                () -> client.send(request, HttpResponse.BodyHandlers.discarding()));
            release.countDown();
        }
        assertFalse(server.requests().contains("/hello"));
    }

    @Test(timeout = TIMEOUT)
    public void aLateTriggerOfThePipelineIsNotSent() throws Exception
    {
        Network before = Network.current();
        Network.use(withSlowSettings());
        try (CiTriggerClient trigger = new CiTriggerClient(1))
        {
            assertThrows(HttpTimeoutException.class, () -> trigger.trigger(server.url() + "/hello", "main", null));
            assertTrue(interrupted.await(20, TimeUnit.SECONDS));
        }
        finally
        {
            Network.use(before);
        }
        assertEquals(0, server.requests().size());
    }

    /** Requests that were accepted before are finished, although some of them have not been sent yet. */
    @Test(timeout = TIMEOUT)
    public void anOrderlyShutdownWaitsForThePreparation() throws Exception
    {
        HttpClient client = client(withSlowSettings());
        CompletableFuture<HttpResponse<Void>> answer = send(client, request("/hello").build());
        assertTrue(asked.await(20, TimeUnit.SECONDS));
        client.shutdown();
        assertTrue(send(client, request("/hello").build()).isCompletedExceptionally());
        release.countDown();
        assertEquals(200, answer.get().statusCode());
        assertTrue(client.awaitTermination(LONG));
    }

    /** A reading that was interrupted may have missed certificates, so nobody else may use its result. */
    @Test(timeout = TIMEOUT)
    public void certificatesOfACancelledRequestAreNotKept() throws Exception
    {
        AtomicInteger readings = new AtomicInteger();
        Network network = new Network(_ -> ProxyRoute.DIRECT, () -> "", () ->
        {
            if (readings.incrementAndGet() == 1)
            {
                hang();
            }
            return Set.of();
        });
        try (HttpClient client = client(network))
        {
            CompletableFuture<HttpResponse<Void>> cancelled = send(client, request("/hello").build());
            assertTrue(asked.await(20, TimeUnit.SECONDS));
            cancelled.cancel(true);
            release.countDown();
            assertEquals(200, send(client, request("/hello").build()).get().statusCode());
            assertEquals(2, readings.get());
        }
    }

    /** The proxy has less time, so that it is named before the whole request runs out of time. */
    @Test
    public void onlyAProxyGetsLessTimeForTheConnection()
    {
        NetworkHttpClient client = new NetworkHttpClient(Network.direct(), Duration.ofSeconds(30),
            HttpClient.Redirect.NORMAL);
        assertEquals(Duration.ofSeconds(30), client.connectTimeout(ProxyRoute.DIRECT));
        assertEquals(Duration.ofMillis(22_500),
            client.connectTimeout(new ProxyRoute(ProxyRoute.Type.HTTP, "proxy.example.com", 3128, "", "")));
    }
}
