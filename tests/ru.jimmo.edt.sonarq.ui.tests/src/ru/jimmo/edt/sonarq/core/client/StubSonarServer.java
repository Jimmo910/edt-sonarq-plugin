/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

/** A local HTTP server for tests that can also stall in the middle of an answer. */
public final class StubSonarServer implements AutoCloseable
{
    private final HttpServer server;

    private final ExecutorService executor = Executors.newCachedThreadPool();

    private final CountDownLatch release = new CountDownLatch(1);

    private final CountDownLatch stalled = new CountDownLatch(1);

    private final List<String> requests = new CopyOnWriteArrayList<>();

    private final List<String> authHeaders = new CopyOnWriteArrayList<>();

    /** Starts a server on a free local port. */
    public StubSonarServer() throws IOException
    {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(executor);
        server.start();
    }

    /** Returns the server URL. */
    public String url()
    {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Handles a path with a handler; every request is recorded first. */
    public void on(String path, HttpHandler handler)
    {
        server.createContext(path, exchange ->
        {
            requests.add(exchange.getRequestURI().toString());
            authHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            handler.handle(exchange);
        });
    }

    /** Answers a path with a fixed status and body. */
    public void respond(String path, int status, String body)
    {
        on(path, exchange -> answer(exchange, status, body));
    }

    /** Sends the headers and one byte of the body of a path, and then nothing until the server is closed. */
    public void stall(String path)
    {
        on(path, this::stall);
    }

    /** Stalls one exchange, see {@link #stall(String)}. */
    public void stall(HttpExchange exchange) throws IOException
    {
        exchange.sendResponseHeaders(200, 1000);
        exchange.getResponseBody().write('{');
        exchange.getResponseBody().flush();
        hang();
    }

    /** Sends a body as separate chunks with a pause before each of them. */
    public static void answerSlowly(HttpExchange exchange, Iterable<String> chunks, long pauseMillis)
        throws IOException
    {
        exchange.sendResponseHeaders(200, 0);
        for (String chunk : chunks)
        {
            try
            {
                Thread.sleep(pauseMillis);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                return;
            }
            exchange.getResponseBody().write(chunk.getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
        }
        exchange.close();
    }

    /** Blocks the calling handler until the server is closed. */
    public void hang()
    {
        stalled.countDown();
        try
        {
            release.await();
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /** Waits until some request is stalled. */
    public boolean awaitStalled() throws InterruptedException
    {
        return stalled.await(20, TimeUnit.SECONDS);
    }

    /** Returns the recorded request URIs. */
    public List<String> requests()
    {
        return requests;
    }

    /** Returns the recorded Authorization headers, {@code "null"} for a request without one. */
    public List<String> authHeaders()
    {
        return authHeaders;
    }

    /** Sends a complete answer. */
    public static void answer(HttpExchange exchange, int status, String body) throws IOException
    {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0)
        {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    @Override
    public void close()
    {
        release.countDown();
        server.stop(0);
        executor.shutdownNow();
    }
}
