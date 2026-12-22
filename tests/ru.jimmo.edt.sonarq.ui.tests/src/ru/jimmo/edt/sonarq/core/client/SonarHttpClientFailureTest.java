/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpConnectTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLHandshakeException;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.sun.net.httpserver.HttpHandler;

import ru.jimmo.edt.sonarq.core.net.Redirects;

/** Tests how {@link SonarHttpClient} behaves when the server, the network or the settings are bad. */
public class SonarHttpClientFailureTest
{
    private static final long TEST_TIMEOUT_MILLIS = 60_000L;

    /** Cancellation is promised within about a second; the rest is slack for a loaded CI runner. */
    private static final long PROMPT_MILLIS = 3_000L;

    private static final String VERSION = "/api/server/version";

    private static final String LANGUAGES = "/api/languages/list";

    private static final String EDITION = "/api/navigation/global";

    private static final String BRANCHES = "/api/project_branches/list";

    private static final String VALIDATE = "/api/authentication/validate";

    private StubSonarServer server;

    @Before
    public void setUp() throws IOException
    {
        server = new StubSonarServer();
    }

    @After
    public void tearDown()
    {
        server.close();
    }

    private static SonarHttpClient client(String url, int timeoutSeconds)
    {
        return new SonarHttpClient(SonarConnection.of(url, "secret-token", timeoutSeconds));
    }

    private static SonarServerException failureOf(SonarHttpClient client)
    {
        try (client)
        {
            SonarServerException e = assertThrows(SonarServerException.class, client::serverLanguages);
            assertFalse("a failure must always have a message", e.getMessage().isBlank());
            return e;
        }
    }

    private static long millisSince(long startNanos)
    {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    /** The JDK request timeout ends with the headers, so a body that stalled used to hang the job forever. */
    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void timeoutCoversABodyThatStalls()
    {
        server.stall(LANGUAGES);
        long start = System.nanoTime();
        assertEquals(FailureKind.TIMEOUT, failureOf(client(server.url(), 1)).getKind());
        assertTrue(millisSince(start) < 1_000 + PROMPT_MILLIS);
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void timeoutCoversMissingHeaders()
    {
        server.on(LANGUAGES, exchange -> server.hang());
        assertEquals(FailureKind.TIMEOUT, failureOf(client(server.url(), 1)).getKind());
    }

    /** A large page over a slow link is healthy as long as data keeps arriving. */
    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void aBodyThatKeepsArrivingMayTakeLongerThanTheTimeout() throws Exception
    {
        List<String> chunks = new ArrayList<>(Collections.nCopies(8, " "));
        chunks.add("{\"languages\":[{\"key\":\"bsl\"}]}");
        server.on(LANGUAGES, exchange -> StubSonarServer.answerSlowly(exchange, chunks, 300));
        long start = System.nanoTime();
        try (SonarHttpClient client = client(server.url(), 2))
        {
            assertEquals(Set.of("bsl"), client.serverLanguages());
        }
        assertTrue("the answer must outlast the timeout", millisSince(start) > 2_000);
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void aTricklingBodyIsStoppedByTheCallLimit()
    {
        server.on(LANGUAGES,
            exchange -> StubSonarServer.answerSlowly(exchange, Collections.nCopies(1_000, " "), 50));
        long start = System.nanoTime();
        assertEquals(FailureKind.TIMEOUT, failureOf(limitedClient(Duration.ofSeconds(1))).getKind());
        assertTrue(millisSince(start) < 1_000 + PROMPT_MILLIS);
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void aRetryThatDoesNotFitInTheCallLimitIsNotMade()
    {
        server.on(LANGUAGES, exchange ->
        {
            exchange.getResponseHeaders().add("Retry-After", "4");
            StubSonarServer.answer(exchange, 503, "");
        });
        assertEquals(503, failureOf(limitedClient(Duration.ofSeconds(3))).getStatusCode());
        assertEquals(1, server.requests().size());
    }

    private SonarHttpClient limitedClient(Duration callLimit)
    {
        return new SonarHttpClient(SonarConnection.of(server.url(), "secret-token", 30), callLimit);
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void cancellingTheMonitorAbortsAStalledRequest() throws Exception
    {
        server.stall(LANGUAGES);
        assertCancelledPromptly(server::awaitStalled);
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void cancellingTheMonitorAbortsTheWaitBeforeARetry() throws Exception
    {
        server.on(LANGUAGES, exchange ->
        {
            exchange.getResponseHeaders().add("Retry-After", "5");
            StubSonarServer.answer(exchange, 503, "");
        });
        assertCancelledPromptly(() ->
        {
            while (server.requests().isEmpty())
            {
                Thread.sleep(10);
            }
            return true;
        });
        assertEquals(1, server.requests().size());
    }

    /** Waits for the moment to cancel at. */
    private interface Moment
    {
        boolean await() throws InterruptedException;
    }

    private void assertCancelledPromptly(Moment moment) throws InterruptedException
    {
        NullProgressMonitor monitor = new NullProgressMonitor();
        AtomicLong cancelledAt = new AtomicLong();
        Thread canceller = new Thread(() ->
        {
            try
            {
                moment.await();
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
            cancelledAt.set(System.nanoTime());
            monitor.setCanceled(true);
        });
        canceller.start();
        try (SonarHttpClient client = client(server.url(), 50))
        {
            assertThrows(OperationCanceledException.class,
                () -> RequestCancellation.callWith(monitor, client::serverLanguages));
        }
        assertTrue(millisSince(cancelledAt.get()) < PROMPT_MILLIS);
        canceller.join();
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void interruptAbortsAStalledRequestAndIsPreserved() throws Exception
    {
        server.stall(LANGUAGES);
        AtomicReference<SonarServerException> failure = new AtomicReference<>();
        AtomicBoolean interrupted = new AtomicBoolean();
        Thread caller = new Thread(() ->
        {
            failure.set(failureOf(client(server.url(), 50)));
            interrupted.set(Thread.currentThread().isInterrupted());
        });
        caller.start();
        assertTrue(server.awaitStalled());
        caller.interrupt();
        caller.join(PROMPT_MILLIS);
        assertFalse(caller.isAlive());
        assertEquals(FailureKind.INTERRUPTED, failure.get().getKind());
        assertTrue(interrupted.get());
    }

    /** The JDK reports an unresolvable host by a ConnectException without a message. */
    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void unresolvableHostIsReportedWithAMessage()
    {
        assertEquals(FailureKind.UNKNOWN_HOST, failureOf(client("http://sonar.invalid", 30)).getKind());
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void closedPortIsReportedAsRefusedConnection() throws IOException
    {
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")))
        {
            port = socket.getLocalPort();
        }
        assertEquals(FailureKind.CONNECTION_REFUSED,
            failureOf(client("http://127.0.0.1:" + port, 10)).getKind());
    }

    @Test
    public void transportFailuresAreClassifiedByTheirCauseChain()
    {
        ConnectException unresolved = new ConnectException();
        unresolved.initCause(new UnresolvedAddressException());
        assertEquals(FailureKind.UNKNOWN_HOST, SonarHttpClient.kindOf(unresolved));
        assertEquals(FailureKind.CONNECTION_REFUSED, SonarHttpClient.kindOf(new ConnectException()));
        assertEquals(FailureKind.TIMEOUT, SonarHttpClient.kindOf(new HttpConnectTimeoutException("slow")));
        assertEquals(FailureKind.TLS,
            SonarHttpClient.kindOf(new IOException(new SSLHandshakeException("untrusted"))));
        assertEquals(FailureKind.NETWORK, SonarHttpClient.kindOf(new IOException("reset")));
    }

    @Test
    public void invalidUrlsAreReportedNotThrownUnchecked()
    {
        for (String url : List.of("", "sonar.example.com", "http://bad host", "ftp://example.com"))
        {
            assertEquals(url, FailureKind.INVALID_URL, failureOf(client(url, 10)).getKind());
        }
    }

    /** The JDK exception quotes the rejected header value, which is the token. */
    @Test
    public void aTokenThatCannotBeSentIsReportedWithoutQuotingIt()
    {
        SonarServerException e =
            failureOf(new SonarHttpClient(SonarConnection.of(server.url(), "bad\nsecret", 10)));
        assertEquals(FailureKind.INVALID_TOKEN, e.getKind());
        assertFalse(e.getMessage().contains("secret"));
        assertNull(e.getCause());
    }

    @Test
    public void anExceptionNeverHasABlankMessage()
    {
        assertEquals("java.net.ConnectException",
            new SonarServerException((String)null, new ConnectException()).getMessage());
        assertEquals("HTTP 502", new SonarServerException(502, " ").getMessage());
        assertEquals("TIMEOUT", new SonarServerException(FailureKind.TIMEOUT, null, null).getMessage());
    }

    @Test
    public void httpErrorsHaveTypedKinds()
    {
        assertEquals(FailureKind.UNAUTHORIZED, new SonarServerException(401, "").getKind());
        assertEquals(FailureKind.FORBIDDEN, new SonarServerException(403, "").getKind());
        assertEquals(FailureKind.NOT_FOUND, new SonarServerException(404, "").getKind());
        assertEquals(FailureKind.RATE_LIMITED, new SonarServerException(429, "").getKind());
        assertEquals(FailureKind.REJECTED, new SonarServerException(400, "").getKind());
        assertEquals(FailureKind.SERVER_ERROR, new SonarServerException(500, "").getKind());
    }

    @Test
    public void anHtmlPageIsNotASonarQubeAnswer() throws Exception
    {
        server.respond(LANGUAGES, 200, "<!DOCTYPE html><html><body>Sign in</body></html>");
        server.respond(VERSION, 200, "<html>10.4</html>");
        assertEquals(FailureKind.NOT_SONARQUBE, failureOf(client(server.url(), 10)).getKind());
        try (SonarHttpClient client = client(server.url(), 10))
        {
            assertEquals(FailureKind.NOT_SONARQUBE,
                assertThrows(SonarServerException.class, client::serverVersion).getKind());
        }
    }

    @Test
    public void anEmptyAnswerIsNotASonarQubeAnswer()
    {
        server.respond(LANGUAGES, 200, "");
        assertEquals(FailureKind.NOT_SONARQUBE, failureOf(client(server.url(), 10)).getKind());
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void temporaryFailuresAreRetriedTwice() throws Exception
    {
        for (int status : new int[] { 429, 502, 503, 504 })
        {
            String path = "/s" + status;
            AtomicInteger calls = new AtomicInteger();
            server.on(path, exchange ->
            {
                exchange.getResponseHeaders().add("Retry-After", "0");
                boolean ready = calls.incrementAndGet() == 3;
                StubSonarServer.answer(exchange, ready ? 200 : status, ready ? "{\"languages\":[]}" : "busy");
            });
            try (SonarHttpClient client = client(server.url() + path, 30))
            {
                assertTrue(client.serverLanguages().isEmpty());
            }
            assertEquals(3, calls.get());
        }
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void retriesStopAfterTheSecondOne()
    {
        server.respond(LANGUAGES, 503, "busy");
        assertEquals(503, failureOf(client(server.url(), 30)).getStatusCode());
        assertEquals(3, server.requests().size());
    }

    @Test
    public void otherErrorsAreNotRetried()
    {
        for (int status : new int[] { 400, 403, 404, 500 })
        {
            String path = "/s" + status;
            server.respond(path, status, "no");
            int before = server.requests().size();
            assertEquals(status, failureOf(client(server.url() + path, 10)).getStatusCode());
            assertEquals(before + 1, server.requests().size());
        }
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void aLongRetryAfterIsReportedAtOnce()
    {
        server.on(LANGUAGES, exchange ->
        {
            exchange.getResponseHeaders().add("Retry-After", "3600");
            StubSonarServer.answer(exchange, 429, "");
        });
        assertEquals(FailureKind.RATE_LIMITED, failureOf(client(server.url(), 50)).getKind());
        assertEquals(1, server.requests().size());
    }

    @Test
    public void retryAfterAcceptsSecondsAndDates()
    {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        assertEquals(2_000, SonarHttpClient.retryDelayMillis(Optional.of("2"), 0, now));
        assertEquals(3_000,
            SonarHttpClient.retryDelayMillis(Optional.of("Thu, 01 Jan 2026 00:00:03 GMT"), 0, now));
        assertEquals(0, SonarHttpClient.retryDelayMillis(Optional.of("Wed, 31 Dec 2025 00:00:00 GMT"), 0, now));
        assertEquals(500, SonarHttpClient.retryDelayMillis(Optional.of("soon"), 0, now));
        assertEquals(1_000, SonarHttpClient.retryDelayMillis(Optional.empty(), 1, now));
    }

    @Test
    public void anAuthErrorAfterARedirectToAnotherServerNamesThatServer() throws Exception
    {
        try (StubSonarServer target = new StubSonarServer())
        {
            redirect(LANGUAGES, target.url() + "/sonar" + LANGUAGES);
            target.respond("/sonar", 401, "");
            SonarServerException e = failureOf(client(server.url(), 10));
            assertEquals(FailureKind.REDIRECTED, e.getKind());
            assertEquals(target.url() + "/sonar", e.getSubject());
            assertEquals("the token must not be offered to the other server", 1, target.requests().size());
        }
    }

    @Test
    public void tokenValidationNoticesThatARedirectDroppedTheToken() throws Exception
    {
        try (StubSonarServer target = new StubSonarServer();
            SonarHttpClient client = client(server.url(), 10))
        {
            redirect(VALIDATE, target.url() + VALIDATE);
            target.respond(VALIDATE, 200, "{\"valid\":true}");
            assertEquals(FailureKind.REDIRECTED,
                assertThrows(SonarServerException.class, client::validateToken).getKind());
        }
    }

    private void redirect(String path, String location)
    {
        redirect(server, path, location);
    }

    private static void redirect(StubSonarServer from, String path, String location)
    {
        from.on(path, exchange ->
        {
            exchange.getResponseHeaders().add("Location", location);
            StubSonarServer.answer(exchange, 302, "");
        });
    }

    @Test
    public void originComparisonFollowsTheRuleForDroppingTheToken()
    {
        URI base = URI.create("http://sonar.example.com/api");
        assertFalse(Redirects.leaveOrigin(base, URI.create("HTTP://sonar.example.com/other")));
        assertTrue(Redirects.leaveOrigin(base, URI.create("http://sonar.example.com:80/api")));
        assertTrue(Redirects.leaveOrigin(base, URI.create("http://SONAR.example.com/api")));
        assertTrue(Redirects.leaveOrigin(base, URI.create("https://sonar.example.com/api")));
        assertTrue(Redirects.leaveOrigin(base, URI.create("http://other.example.com/api")));
        assertTrue(Redirects.leaveOrigin(base, URI.create("http://sonar.example.com:9000/api")));
        assertEquals("https://sonar.example.com/ctx", SonarHttpClient.redirectBaseUrl(
            URI.create("https://sonar.example.com/ctx/api/x?q=1"), "/api/x?q=1"));
        assertEquals("https://sso.example.com", SonarHttpClient.redirectBaseUrl(
            URI.create("https://sso.example.com/login"), "/api/x"));
    }

    @Test
    public void validateTokenReportsTheServerVerdict() throws Exception
    {
        server.respond(VALIDATE, 200, "{\"valid\":false}");
        try (SonarHttpClient client = client(server.url(), 10))
        {
            assertFalse(client.validateToken());
        }
    }

    /** Servers that know only Basic call a good token sent as Bearer invalid, with status 200. */
    @Test
    public void validateTokenTriesBasicWhenBearerIsNotAccepted() throws Exception
    {
        server.on(VALIDATE, exchange ->
        {
            boolean basic = exchange.getRequestHeaders().getFirst("Authorization").startsWith("Basic ");
            StubSonarServer.answer(exchange, 200, "{\"valid\":" + basic + "}");
        });
        try (SonarHttpClient client = client(server.url(), 10))
        {
            assertTrue(client.validateToken());
        }
    }

    @Test
    public void anEmptyTokenSendsNoCredentials() throws Exception
    {
        server.respond(VALIDATE, 200, "{\"valid\":true}");
        try (SonarHttpClient client = new SonarHttpClient(SonarConnection.of(server.url(), "", 10)))
        {
            assertTrue(client.validateToken());
        }
        assertEquals(List.of("null"), server.authHeaders());
    }

    /** An empty edition would hide that the configured address is the wrong one. */
    @Test
    public void theEditionRequestReportsARedirectToAnotherServer() throws Exception
    {
        try (StubSonarServer target = new StubSonarServer();
            SonarHttpClient client = client(server.url(), 10))
        {
            redirect(EDITION, target.url() + EDITION);
            target.respond(EDITION, 401, "");
            assertEquals(FailureKind.REDIRECTED,
                assertThrows(SonarServerException.class, client::serverEdition).getKind());
        }
    }

    /** The token is dropped at the first redirect and is not restored when the next one leads back. */
    @Test
    public void tokenValidationNoticesARedirectThroughAnotherServer() throws Exception
    {
        try (StubSonarServer other = new StubSonarServer();
            SonarHttpClient client = client(server.url(), 10))
        {
            redirect(VALIDATE, other.url() + "/hop");
            redirect(other, "/hop", server.url() + "/back");
            server.respond("/back", 200, "{\"valid\":true}");
            assertEquals(FailureKind.REDIRECTED,
                assertThrows(SonarServerException.class, client::validateToken).getKind());
            assertEquals("null", server.authHeaders().get(1));
        }
    }

    @Test
    public void tokenValidationNoticesARedirectOfTheBasicAttempt() throws Exception
    {
        try (StubSonarServer target = new StubSonarServer();
            SonarHttpClient client = client(server.url(), 10))
        {
            target.respond(VALIDATE, 200, "{\"valid\":true}");
            onBasicAttempt(exchange ->
            {
                exchange.getResponseHeaders().add("Location", target.url() + VALIDATE);
                StubSonarServer.answer(exchange, 302, "");
            });
            assertEquals(FailureKind.REDIRECTED,
                assertThrows(SonarServerException.class, client::validateToken).getKind());
        }
    }

    /** A busy server says nothing about the token. */
    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void anHttpErrorOfTheBasicAttemptIsNotAVerdict() throws Exception
    {
        AtomicInteger status = new AtomicInteger();
        onBasicAttempt(exchange ->
        {
            exchange.getResponseHeaders().add("Retry-After", "0");
            StubSonarServer.answer(exchange, status.get(), "");
        });
        for (int code : new int[] { 429, 503 })
        {
            status.set(code);
            try (SonarHttpClient client = client(server.url(), 10))
            {
                assertEquals(code,
                    assertThrows(SonarServerException.class, client::validateToken).getStatusCode());
            }
        }
    }

    private void onBasicAttempt(HttpHandler handler)
    {
        server.on(VALIDATE, exchange ->
        {
            if (exchange.getRequestHeaders().getFirst("Authorization").startsWith("Basic "))
            {
                handler.handle(exchange);
                return;
            }
            StubSonarServer.answer(exchange, 200, "{\"valid\":false}");
        });
    }

    @Test
    public void aUrlWithUserInformationIsRefused()
    {
        for (String url : List.of("http://user:s3cret@127.0.0.1:1", "https://s3cret@sonar.example.com/ctx",
            "http://user:s3cret@bad_host", "http://user:s3cret%@127.0.0.1"))
        {
            assertWithoutSecret(FailureKind.URL_WITH_CREDENTIALS, failureOf(client(url, 10)));
        }
    }

    @Test
    public void anInvalidUrlIsNotQuoted()
    {
        for (String url : List.of("http://bad host?key=s3cret", "ftp://example.com?key=s3cret"))
        {
            assertWithoutSecret(FailureKind.INVALID_URL, failureOf(client(url, 10)));
        }
    }

    /** The JDK quotes the whole address when it cannot parse it. */
    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void aMalformedRedirectAddressIsNotQuoted()
    {
        redirect(LANGUAGES, "http://user:s3cret@bad host/?ticket=s3cret");
        assertWithoutSecret(FailureKind.NETWORK, failureOf(client(server.url(), 10)));
    }

    private static void assertWithoutSecret(FailureKind kind, SonarServerException e)
    {
        assertEquals(e.getMessage(), kind, e.getKind());
        assertFalse(e.getMessage(), e.getMessage().contains("s3cret"));
        assertNull("the cause is logged too", e.getCause());
    }

    @Test(timeout = TEST_TIMEOUT_MILLIS)
    public void failuresAreReportedWithoutTheQuery() throws Exception
    {
        AtomicInteger calls = new AtomicInteger();
        server.on(BRANCHES, exchange ->
        {
            switch (calls.incrementAndGet())
            {
                case 1 -> StubSonarServer.answer(exchange, 500, "");
                case 2 -> StubSonarServer.answer(exchange, 200, "<html>");
                case 3 -> exchange.close();
                default -> server.stall(exchange);
            }
        });
        try (SonarHttpClient client = client(server.url(), 1))
        {
            for (int i = 0; i < 4; i++)
            {
                String message =
                    assertThrows(SonarServerException.class, () -> client.listBranches("secret-key")).getMessage();
                assertTrue(message, message.contains(BRANCHES));
                assertFalse(message, message.contains("secret-key"));
            }
        }
    }
}
