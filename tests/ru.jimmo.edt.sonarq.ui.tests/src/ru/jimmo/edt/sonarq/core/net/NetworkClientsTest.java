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
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.analysis.CiTriggerClient;
import ru.jimmo.edt.sonarq.core.analysis.TimeoutDownloads;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClient;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClients;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;

/** Tests that every client of the plug-in uses {@link Network#current()} and explains its failures. */
public class NetworkClientsTest
{
    private static final long TIMEOUT = 60_000;

    private Network before;

    private TestProxy proxy;

    private StubSonarServer server;

    @Before
    public void setUp() throws IOException
    {
        before = Network.current();
        server = new StubSonarServer();
        server.respond("/api/server/version", 200, "10.4.1");
        server.respond("/file", 200, "content");
        proxy = new TestProxy().host("sonar.example.com", URI.create(server.url()).getPort());
        Network.use(new Network(_ -> proxy.route("user", "pr0xy-s3cret"), () -> "", Set::of));
    }

    @After
    public void tearDown() throws IOException
    {
        SonarHttpClients.closeAll();
        Network.use(before);
        proxy.close();
        server.close();
    }

    private static SonarConnection connection(String url)
    {
        return SonarConnection.of(url, "token", 10);
    }

    @Test(timeout = TIMEOUT)
    public void allClientsUseTheProxy() throws Exception
    {
        proxy.protect("user", "pr0xy-s3cret");
        assertEquals("10.4.1", SonarHttpClients.shared(connection("http://sonar.example.com")).serverVersion());
        try (CiTriggerClient trigger = new CiTriggerClient(10))
        {
            assertEquals(200, trigger.trigger("http://sonar.example.com/file?ref={branch}", "main", "Bearer secret"));
        }
        TimeoutDownloads.open("http://sonar.example.com/file").close();
        assertEquals(3, proxy.requests().stream().map(String::toLowerCase)
            .filter(head -> head.contains("proxy-authorization")).count());
        assertEquals("Bearer token", server.authHeaders().get(0));
    }

    @Test(timeout = TIMEOUT)
    public void theExplanationNamesTheProxyAndNoPassword()
    {
        proxy.protect("user", "another");
        String address = "127.0.0.1:" + proxy.port();
        SonarHttpClient client = SonarHttpClients.shared(connection("http://sonar.example.com"));
        SonarServerException failure = assertThrows(SonarServerException.class, client::serverVersion);
        assertEquals(FailureKind.PROXY_AUTHENTICATION, failure.getKind());
        String byKind = ServerFailureMessages.headline(FailureKind.PROXY_AUTHENTICATION);
        assertEquals("the sessions keep only the kind", ServerFailureMessages.headline(failure), byKind);
        String download = assertThrows(IOException.class,
            () -> TimeoutDownloads.open("http://sonar.example.com/file")).getMessage();
        String trigger;
        try (CiTriggerClient ci = new CiTriggerClient(10))
        {
            trigger = assertThrows(IOException.class,
                () -> ci.trigger("http://sonar.example.com/file", "main", null)).getMessage();
        }
        for (String text : new String[] { byKind, download, trigger, ServerFailureMessages.describe(failure) })
        {
            assertTrue(text, text.startsWith(byKind) && text.contains(address));
            assertFalse(text, text.contains("pr0xy-s3cret"));
        }
        SonarHttpClients.closeAll();
        assertFalse(ServerFailureMessages.headline(FailureKind.PROXY_AUTHENTICATION).contains(address));
    }

    /** Reading the settings may wait for the master password; the user can still cancel. */
    @Test(timeout = TIMEOUT)
    public void aRequestThatWaitsForTheSettingsCanBeCancelled() throws Exception
    {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Network slow = new Network(_ ->
        {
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
        NullProgressMonitor monitor = new NullProgressMonitor();
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        try (SonarHttpClient client = new SonarHttpClient(connection(server.url()), slow))
        {
            Thread caller = Thread.ofPlatform().start(() ->
            {
                try
                {
                    RequestCancellation.callWith(monitor, client::serverVersion);
                }
                catch (SonarServerException | RuntimeException e)
                {
                    thrown.set(e);
                }
            });
            assertTrue(asked.await(20, TimeUnit.SECONDS));
            monitor.setCanceled(true);
            caller.join(TimeUnit.SECONDS.toMillis(20));
            assertTrue(String.valueOf(thrown.get()), thrown.get() instanceof OperationCanceledException);
        }
        finally
        {
            release.countDown();
        }
    }
}
