/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import ru.jimmo.edt.sonarq.core.client.StubSonarServer;

/** A local HTTPS server that looks like SonarQube as far as the test of a connection goes. */
public final class TlsServer implements AutoCloseable
{
    private final HttpsServer server;

    private final ExecutorService executor = Executors.newCachedThreadPool();

    private final List<Headers> requests = new CopyOnWriteArrayList<>();

    /** Starts it with one of the {@link TestCertificates}. */
    public TlsServer(String certificate) throws IOException, GeneralSecurityException
    {
        server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(TestCertificates.get().serverContext(certificate)));
        server.setExecutor(executor);
        respond("/", "hello");
        respond("/api/server/version", "10.4.1");
        respond("/api/authentication/validate", "{\"valid\":true}");
        server.start();
    }

    private void respond(String path, String body)
    {
        server.createContext(path, exchange ->
        {
            requests.add(exchange.getRequestHeaders());
            StubSonarServer.answer(exchange, 200, body);
        });
    }

    /** Leads from a path to another address. */
    public TlsServer redirect(String path, String location)
    {
        server.createContext(path, exchange ->
        {
            exchange.getResponseHeaders().add("Location", location);
            StubSonarServer.answer(exchange, 302, "moved");
        });
        return this;
    }

    public int port()
    {
        return server.getAddress().getPort();
    }

    /** The headers of the requests. */
    public List<Headers> requests()
    {
        return requests;
    }

    @Override
    public void close()
    {
        server.stop(0);
        executor.shutdownNow();
    }
}
