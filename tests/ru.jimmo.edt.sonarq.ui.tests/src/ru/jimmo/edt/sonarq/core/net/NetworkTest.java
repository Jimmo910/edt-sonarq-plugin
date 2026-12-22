/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;

/** Tests both kinds of connections of {@link Network} with a real proxy and real servers on this computer. */
public class NetworkTest
{
    private static final long TIMEOUT = 60_000;

    private static final String PASSWORD = "pr0xy-s3cret";

    private static final String PLAIN = "http://plain.example.com/hello?a=1";

    private static final String SECURE = "https://" + TestCertificates.HOST + "/";

    private final AtomicReference<ProxyRoute> route = new AtomicReference<>(ProxyRoute.DIRECT);

    private final AtomicReference<String> certificateFile = new AtomicReference<>("");

    private final AtomicReference<RuntimeException> settingsFailure = new AtomicReference<>();

    private final Network network = new Network(_ -> settings(), certificateFile::get, TestCertificates::system);

    private final HttpClient client = network.newHttpClient(Duration.ofSeconds(10), HttpClient.Redirect.NORMAL);

    private StubSonarServer server;

    private TestProxy proxy;

    @Before
    public void setUp() throws IOException
    {
        server = new StubSonarServer();
        server.on("/hello", exchange -> StubSonarServer.answer(exchange, 200,
            "hello " + exchange.getRequestHeaders().getFirst("Proxy-Authorization")));
        proxy = new TestProxy().host("plain.example.com", URI.create(server.url()).getPort());
    }

    @After
    public void tearDown() throws IOException
    {
        client.shutdownNow();
        proxy.close();
        server.close();
    }

    private ProxyRoute settings()
    {
        if (settingsFailure.get() != null)
        {
            throw settingsFailure.get();
        }
        return route.get();
    }

    private String get(String address) throws IOException, InterruptedException
    {
        return client.send(HttpRequest.newBuilder(URI.create(address)).build(), HttpResponse.BodyHandlers.ofString())
            .body();
    }

    private String download(String address) throws IOException
    {
        try (InputStream in = network.open(address))
        {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Both clients fail for the same reason and give no password away. */
    private ConnectionException assertBothFail(FailureKind kind, String address)
    {
        ConnectionException failure = assertThrows(ConnectionException.class, () -> get(address));
        ConnectionException download = assertThrows(ConnectionException.class, () -> download(address));
        for (ConnectionException e : new ConnectionException[] { failure, download })
        {
            StringWriter log = new StringWriter();
            e.printStackTrace(new PrintWriter(log));
            assertEquals(log.toString(), kind, e.kind());
            assertFalse(log.toString(), log.toString().contains(PASSWORD));
            assertFalse(log.toString(), log.toString().contains(proxy.route("user", PASSWORD).authorization()));
        }
        assertEquals(failure.subject(), download.subject());
        return failure;
    }

    @Test(timeout = TIMEOUT)
    public void plainRequestsGoThroughTheProxy() throws Exception
    {
        route.set(proxy.route());
        assertEquals("hello null", get(PLAIN));
        assertEquals("hello null", download(PLAIN));
        assertEquals(2, proxy.requests().size());
        assertTrue(proxy.requests().get(0).startsWith("GET " + PLAIN));
    }

    @Test(timeout = TIMEOUT)
    public void theProxyGetsItsPassword() throws Exception
    {
        proxy.protect("user", PASSWORD);
        route.set(proxy.route("user", PASSWORD));
        assertEquals("hello null", get(PLAIN));
        assertEquals("hello null", download(PLAIN));
    }

    @Test(timeout = TIMEOUT)
    public void aMissingOrWrongPasswordIsNamed()
    {
        proxy.protect("user", PASSWORD);
        route.set(proxy.route());
        assertEquals("127.0.0.1:" + proxy.port(), assertBothFail(FailureKind.PROXY_AUTHENTICATION, PLAIN).subject());
        assertBothFail(FailureKind.PROXY_AUTHENTICATION, SECURE);
        proxy.protect("user", "another");
        route.set(proxy.route("user", PASSWORD));
        int before = proxy.requests().size();
        assertBothFail(FailureKind.PROXY_AUTHENTICATION, PLAIN);
        assertTrue("a wrong password must not be tried again and again", proxy.requests().size() - before <= 3);
    }

    /** The default of Java, see {@link TunnelPasswordTest} for the setting that changes it. */
    @Test(timeout = TIMEOUT)
    public void javaKeepsThePasswordBackForATunnel()
    {
        proxy.protect("user", PASSWORD);
        route.set(proxy.route("user", PASSWORD));
        assertBothFail(FailureKind.PROXY_PASSWORD_BLOCKED, SECURE);
    }

    @Test(timeout = TIMEOUT)
    public void anotherLoginSchemeIsNamed()
    {
        proxy.protect("user", PASSWORD).challenge("NTLM");
        route.set(proxy.route());
        assertEquals(FailureKind.PROXY_SCHEME, assertThrows(ConnectionException.class, () -> get(PLAIN)).kind());
        assertEquals(FailureKind.PROXY_SCHEME, assertThrows(ConnectionException.class, () -> get(SECURE)).kind());
    }

    /** The downloads of Java know Digest, but the user is told that the password goes out with Basic only. */
    @Test(timeout = TIMEOUT)
    public void thePasswordIsNotUsedForAnotherScheme()
    {
        proxy.protect("user", PASSWORD).challenge("Digest realm=\"test\", nonce=\"1\", qop=\"auth\"");
        route.set(proxy.route("user", PASSWORD));
        for (String address : new String[] { PLAIN, SECURE })
        {
            assertThrows(IOException.class, () -> download(address));
        }
        assertTrue(proxy.requests().stream().map(String::toLowerCase)
            .noneMatch(head -> head.contains("proxy-authorization")));
        route.set(proxy.route());
        assertBothFail(FailureKind.PROXY_SCHEME, PLAIN);
        assertBothFail(FailureKind.PROXY_SCHEME, SECURE);
    }

    @Test(timeout = TIMEOUT)
    public void aProxyThatRefusesTheTunnelIsNamed()
    {
        proxy.refuse(403);
        route.set(proxy.route());
        assertTrue(assertBothFail(FailureKind.PROXY_REFUSED, SECURE).getMessage().contains("403"));
    }

    @Test(timeout = TIMEOUT)
    public void anUnreachableProxyIsNamed() throws Exception
    {
        int port;
        try (ServerSocket free = new ServerSocket(0, 1, InetAddress.getLoopbackAddress()))
        {
            port = free.getLocalPort();
        }
        route.set(new ProxyRoute(ProxyRoute.Type.HTTP, "127.0.0.1", port, "user", PASSWORD));
        assertEquals("127.0.0.1:" + port, assertBothFail(FailureKind.PROXY_UNREACHABLE, PLAIN).subject());
        assertBothFail(FailureKind.PROXY_UNREACHABLE, SECURE);
        route.set(new ProxyRoute(ProxyRoute.Type.HTTP, "proxy.invalid", 3128, "", ""));
        assertBothFail(FailureKind.PROXY_UNREACHABLE, PLAIN);
    }

    /** The client of Java would silently go past it. */
    @Test(timeout = TIMEOUT)
    public void aSocksProxyIsRefused()
    {
        route.set(new ProxyRoute(ProxyRoute.Type.SOCKS, "127.0.0.1", 1080, "", ""));
        assertBothFail(FailureKind.PROXY_SOCKS, server.url() + "/hello");
        assertTrue(server.requests().isEmpty());
    }

    @Test(timeout = TIMEOUT)
    public void aProxyHostWithAPasswordIsRefused()
    {
        for (ProxyRoute.Type type : new ProxyRoute.Type[] { ProxyRoute.Type.HTTP, ProxyRoute.Type.SOCKS })
        {
            route.set(new ProxyRoute(type, "somebody:" + PASSWORD + "@127.0.0.1", proxy.port(), "", ""));
            ConnectionException failure = assertBothFail(FailureKind.PROXY_ADDRESS, server.url() + "/hello");
            assertFalse(failure.getMessage(), failure.getMessage().contains("somebody"));
            assertEquals("", failure.subject());
            assertEquals(type + " 127.0.0.1:" + proxy.port(), route.get().toString());
        }
        assertTrue(proxy.requests().isEmpty());
        assertTrue(server.requests().isEmpty());
    }

    /** A direct connection could go past the proxy the user wants. */
    @Test(timeout = TIMEOUT)
    public void withoutTheProxySettingsNothingIsSent()
    {
        settingsFailure.set(new IllegalStateException(PASSWORD));
        assertBothFail(FailureKind.PROXY_SETTINGS, server.url() + "/hello");
        assertTrue(server.requests().isEmpty());
    }

    @Test(timeout = TIMEOUT)
    public void aChangeOfTheProxyHasAnEffectAtOnce() throws Exception
    {
        String address = server.url() + "/hello";
        assertEquals("hello null", get(address));
        assertTrue(proxy.requests().isEmpty());
        route.set(proxy.route());
        assertEquals("hello null", get(address));
        assertEquals(1, proxy.requests().size());
        route.set(ProxyRoute.DIRECT);
        assertEquals("hello null", get(address));
        assertEquals(1, proxy.requests().size());
    }

    @Test(timeout = TIMEOUT)
    public void aServerNeverGetsThePasswordOfTheProxy() throws Exception
    {
        trustIssuer();
        try (TlsServer secure = new TlsServer(TestCertificates.GOOD))
        {
            proxy.host(TestCertificates.HOST, secure.port());
            route.set(proxy.route("user", PASSWORD));
            assertEquals("hello", get(SECURE));
            assertEquals("hello", download(SECURE));
            assertEquals(2, secure.requests().size());
            secure.requests().forEach(headers -> assertFalse(headers.containsKey("Proxy-Authorization")));
            assertTrue(proxy.requests().get(0).startsWith("CONNECT " + TestCertificates.HOST));
        }
    }

    private void trustIssuer() throws IOException
    {
        certificateFile.set(TestCertificates.get().issuerFile().toString());
    }

    private ConnectionException assertRefused(FailureKind kind, String certificate) throws Exception
    {
        try (TlsServer secure = new TlsServer(certificate))
        {
            ConnectionException failure = assertBothFail(kind, "https://localhost:" + secure.port() + "/");
            assertTrue(secure.requests().isEmpty());
            return failure;
        }
    }

    @Test(timeout = TIMEOUT)
    public void anUnknownIssuerIsNamed() throws Exception
    {
        assertEquals(TestCertificates.ISSUER,
            assertRefused(FailureKind.CERTIFICATE_ISSUER, TestCertificates.GOOD).subject());
    }

    @Test(timeout = TIMEOUT)
    public void anotherHostNameIsRefusedAlthoughTheIssuerIsTrusted() throws Exception
    {
        trustIssuer();
        assertEquals("other.example.com",
            assertRefused(FailureKind.CERTIFICATE_HOST, TestCertificates.OTHER_HOST).subject());
    }

    /** A usual way around a self-signed certificate, which another plug-in may have taken for the whole process. */
    @Test(timeout = TIMEOUT)
    public void theHostNameIsCheckedWhateverTheProcessHasSet() throws Exception
    {
        trustIssuer();
        HostnameVerifier before = HttpsURLConnection.getDefaultHostnameVerifier();
        HttpsURLConnection.setDefaultHostnameVerifier((_, _) -> true);
        try (TlsServer other = new TlsServer(TestCertificates.OTHER_HOST);
            TlsServer good = new TlsServer(TestCertificates.GOOD))
        {
            assertBothFail(FailureKind.CERTIFICATE_HOST, "https://localhost:" + other.port() + "/");
            String direct = "https://localhost:" + good.port() + "/";
            good.redirect("/moved", direct).redirect("/astray", "https://localhost:" + other.port() + "/");
            assertBothFail(FailureKind.CERTIFICATE_HOST, direct + "astray");
            for (String address : new String[] { direct, "https://127.0.0.1:" + good.port() + "/", direct + "moved" })
            {
                assertEquals(address, "hello", get(address));
                assertEquals(address, "hello", download(address));
            }

            route.set(proxy.host(TestCertificates.HOST, good.port()).route());
            good.redirect("/tunnel", SECURE);
            for (String address : new String[] { SECURE, SECURE + "tunnel" })
            {
                assertEquals(address, "hello", get(address));
                assertEquals(address, "hello", download(address));
            }
            proxy.host("wrong.example.com", good.port());
            assertBothFail(FailureKind.CERTIFICATE_HOST, "https://wrong.example.com/");
            assertTrue(other.requests().isEmpty());
        }
        finally
        {
            HttpsURLConnection.setDefaultHostnameVerifier(before);
        }
    }

    /** For a client that does not ask for the check, as the one of Java with a certain system property. */
    @Test(timeout = TIMEOUT)
    public void aConnectionWithoutTheCheckOfTheHostNameIsRefused() throws Exception
    {
        trustIssuer();
        SSLContext context = network.loadTrust().context();
        try (TlsServer secure = new TlsServer(TestCertificates.GOOD))
        {
            try (SSLSocket socket =
                (SSLSocket)context.getSocketFactory().createSocket("localhost", secure.port()))
            {
                assertThrows(SSLHandshakeException.class, socket::startHandshake);
            }
            try (SSLSocket socket = (SSLSocket)new HostCheckingSocketFactory(context.getSocketFactory())
                .createSocket("localhost", secure.port()))
            {
                socket.startHandshake();
            }
        }
        X509Certificate[] chain =
            CertificateFile.read(TestCertificates.get().issuerFile()).toArray(new X509Certificate[0]);
        ExplainingTrustManager manager =
            new ExplainingTrustManager(Trust.store(CertificateFile.read(TestCertificates.get().issuerFile())));
        SSLEngine engine = context.createSSLEngine("localhost", 443);
        String refusal = assertThrows(CertificateException.class,
            () -> manager.checkServerTrusted(chain, "UNKNOWN", engine)).getMessage();
        assertTrue(refusal, refusal.contains("host name"));
        assertThrows(CertificateException.class, () -> manager.checkServerTrusted(chain, "UNKNOWN"));
    }

    @Test(timeout = TIMEOUT)
    public void anExpiredCertificateIsNamed() throws Exception
    {
        trustIssuer();
        assertFalse(assertRefused(FailureKind.CERTIFICATE_EXPIRED, TestCertificates.EXPIRED).subject().isEmpty());
        assertRefused(FailureKind.CERTIFICATE_NOT_YET_VALID, TestCertificates.FUTURE);
        certificateFile.set("");
        assertRefused(FailureKind.CERTIFICATE_EXPIRED, TestCertificates.EXPIRED);
    }

    @Test(timeout = TIMEOUT)
    public void theCertificateFileIsTakenOverWhileRunning() throws Exception
    {
        Path file = Files.createTempFile("sonarq", ".crt");
        try (TlsServer secure = new TlsServer(TestCertificates.GOOD))
        {
            String address = "https://localhost:" + secure.port() + "/";
            certificateFile.set(file.toString());
            assertEquals(file.toString(), assertBothFail(FailureKind.CERTIFICATE_FILE, address).subject());
            Files.copy(TestCertificates.get().issuerFile(), file, StandardCopyOption.REPLACE_EXISTING);
            assertEquals("hello", get(address));
            assertEquals("hello", download(address));
        }
        finally
        {
            Files.deleteIfExists(file);
        }
    }

    /** A certificate that was installed in the system meanwhile must not need a restart. */
    @Test(timeout = TIMEOUT)
    public void theSystemIsAskedAgainAfterAnUnknownIssuer() throws Exception
    {
        AtomicReference<Set<X509Certificate>> system =
            new AtomicReference<>(TestCertificates.system());
        Network changing = new Network(_ -> ProxyRoute.DIRECT, () -> "", system::get);
        try (TlsServer secure = new TlsServer(TestCertificates.GOOD);
            HttpClient own = changing.newHttpClient(Duration.ofSeconds(10), HttpClient.Redirect.NORMAL))
        {
            HttpRequest request =
                HttpRequest.newBuilder(URI.create("https://localhost:" + secure.port() + "/")).build();
            assertThrows(ConnectionException.class,
                () -> own.send(request, HttpResponse.BodyHandlers.discarding()));
            system.set(Set.copyOf(CertificateFile.read(TestCertificates.get().issuerFile())));
            assertEquals(200, own.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
        }
    }

    /** The settings may ask the system or open the secure storage, so the calling thread, maybe the UI, never waits. */
    @Test(timeout = TIMEOUT)
    public void slowSettingsDoNotHoldTheCaller() throws Exception
    {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Thread> thread = new AtomicReference<>();
        Network slow = new Network(_ ->
        {
            thread.set(Thread.currentThread());
            asked.countDown();
            try
            {
                release.await();
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
            return ProxyRoute.DIRECT;
        }, () -> "", Set::of);
        HttpClient own = slow.newHttpClient(Duration.ofSeconds(10), HttpClient.Redirect.NORMAL);
        HttpRequest request = HttpRequest.newBuilder(URI.create(server.url() + "/hello")).build();
        CompletableFuture<HttpResponse<Void>> answer =
            own.sendAsync(request, HttpResponse.BodyHandlers.discarding());
        assertTrue(asked.await(20, TimeUnit.SECONDS));
        assertNotSame(Thread.currentThread(), thread.get());
        assertFalse(answer.isDone());
        assertTrue(answer.cancel(true));
        own.shutdownNow();
        release.countDown();
        assertTrue("a cancelled request must not be sent", server.requests().isEmpty());
    }

    @Test
    public void thePasswordIsNotInTheText()
    {
        String text = proxy.route("user", PASSWORD).toString();
        assertFalse(text.contains(PASSWORD));
        assertFalse(text.contains("user"));
        assertNotNull(ProxyRoute.DIRECT.toString());
    }
}
