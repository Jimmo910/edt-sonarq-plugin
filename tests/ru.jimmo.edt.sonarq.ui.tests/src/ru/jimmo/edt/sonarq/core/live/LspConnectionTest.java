/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Tests {@link LspConnection} over streams inside this process; the test plays the server. */
public class LspConnectionTest
{
    private static final long TIMEOUT = 30_000L;
    private static final int LIMIT = 10_000;
    private static final int PIPE = 200_000;
    private static final Duration LONG = Duration.ofSeconds(20);

    private final List<String> notifications = new CopyOnWriteArrayList<>();
    private final AtomicInteger ends = new AtomicInteger();
    private PipedOutputStream toClient;
    private InputStream fromClient;
    private LspConnection connection;

    @Before
    public void setUp() throws IOException
    {
        toClient = new PipedOutputStream();
        PipedOutputStream clientOutput = new PipedOutputStream();
        fromClient = new PipedInputStream(clientOutput, PIPE);
        connection = new LspConnection(new PipedInputStream(toClient, PIPE), clientOutput, new LspListener()
        {
            @Override
            public void notificationReceived(String method, JsonObject params)
            {
                notifications.add(method + params);
            }

            @Override
            public void progressCreated(JsonElement token)
            {
                notifications.add("created " + token);
            }

            @Override
            public void connectionClosed()
            {
                ends.incrementAndGet();
            }
        }, LIMIT, "test");
        connection.start();
    }

    @After
    public void tearDown() throws Exception
    {
        connection.close();
        toClient.close();
        assertTrue("the threads have ended", connection.awaitThreads(10_000L));
        assertEquals("the end is reported once", 1, ends.get());
    }

    private void send(String body) throws IOException
    {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        write("Content-Length: " + bytes.length + "\r\n\r\n");
        toClient.write(bytes);
        toClient.flush();
    }

    private void write(String text) throws IOException
    {
        toClient.write(text.getBytes(StandardCharsets.UTF_8));
        toClient.flush();
    }

    private JsonObject receive() throws IOException
    {
        StringBuilder header = new StringBuilder();
        while (!header.toString().endsWith("\r\n\r\n"))
        {
            header.append((char)fromClient.read());
        }
        int length = Integer.parseInt(header.toString().strip().substring("Content-Length: ".length()));
        String body = new String(fromClient.readNBytes(length), StandardCharsets.UTF_8);
        return JsonParser.parseString(body).getAsJsonObject();
    }

    private static Throwable failure(CompletableFuture<?> future)
    {
        return assertThrows(ExecutionException.class, () -> future.get(20, TimeUnit.SECONDS)).getCause();
    }

    private LspClosedException.Reason endAfter(CompletableFuture<?> pending)
    {
        LspClosedException end = (LspClosedException)failure(pending);
        assertEquals(end, connection.closed());
        return end.reason();
    }

    @Test(timeout = TIMEOUT)
    public void countsLengthInBytes() throws Exception
    {
        JsonObject params = new JsonObject();
        params.addProperty("text", "Процедура <&> \u20AC");
        CompletableFuture<JsonElement> answer = connection.request("do", params, LONG);
        JsonObject request = receive();
        assertEquals("2.0", request.get("jsonrpc").getAsString());
        assertEquals(params, request.get("params"));
        send("{\"jsonrpc\":\"2.0\",\"id\":" + request.get("id") + ",\"result\":\"Конец\"}");
        assertEquals("Конец", answer.get().getAsString());
    }

    @Test(timeout = TIMEOUT)
    public void matchesAnswersByIdAndReportsErrors() throws Exception
    {
        CompletableFuture<JsonElement> first = connection.request("a", null, LONG);
        CompletableFuture<JsonElement> second = connection.request("b", null, LONG);
        send("{\"id\":2,\"error\":{\"code\":-32601,\"message\":\"no\"}}");
        send("{\"id\":77,\"result\":1}");
        send("{\"id\":1,\"result\":null}");
        assertTrue(first.get().isJsonNull());
        LspResponseException error = (LspResponseException)failure(second);
        assertEquals(-32601, error.code());
        assertEquals("no", error.getMessage());
    }

    @Test(timeout = TIMEOUT)
    public void malformedAnswerFailsItsRequest() throws Exception
    {
        for (String member : List.of("\"error\":{\"code\":\"x\",\"message\":\"no\"}", "\"error\":{\"code\":1.5}",
            "\"error\":{\"code\":[]}", "\"error\":{}", "\"error\":7", "\"other\":1"))
        {
            CompletableFuture<JsonElement> pending = connection.request("a", null, LONG);
            int id = receive().get("id").getAsInt();
            send("{\"id\":" + id + "," + member + "}");
            assertTrue(member, failure(pending) instanceof LspResponseException);
        }
        CompletableFuture<JsonElement> next = connection.request("b", null, LONG);
        send("{\"id\":" + receive().get("id") + ",\"error\":null,\"result\":3}");
        assertEquals("the connection goes on", 3, next.get().getAsInt());
    }

    /** The first id is 1 modulo 2^32, so a truncated one would answer the request. */
    @Test(timeout = TIMEOUT)
    public void endsOnIdOutOfRange() throws Exception
    {
        endsOnId("4294967297");
    }

    @Test(timeout = TIMEOUT)
    public void endsOnFractionalId() throws Exception
    {
        endsOnId("1.5");
    }

    @Test(timeout = TIMEOUT)
    public void endsOnIdOfAnotherType() throws Exception
    {
        endsOnId("{}");
    }

    @Test(timeout = TIMEOUT)
    public void endsOnAnswerWithoutId() throws Exception
    {
        endsOnId("null");
    }

    private void endsOnId(String id) throws Exception
    {
        CompletableFuture<JsonElement> pending = connection.request("a", null, LONG);
        send("{\"id\":" + id + ",\"result\":1}");
        assertEquals(LspClosedException.Reason.PROTOCOL_ERROR, endAfter(pending));
    }

    @Test(timeout = TIMEOUT)
    public void answersRequestsOfTheServer() throws Exception
    {
        send("{\"id\":5,\"method\":\"workspace/configuration\",\"params\":{\"items\":[{},{}]}}");
        assertEquals("{\"jsonrpc\":\"2.0\",\"id\":5,\"result\":[null,null]}", receive().toString());
        send("{\"id\":\"x\",\"method\":\"client/registerCapability\",\"params\":{\"registrations\":[]}}");
        assertEquals("{\"jsonrpc\":\"2.0\",\"id\":\"x\",\"result\":null}", receive().toString());
        send("{\"id\":6,\"method\":\"window/workDoneProgress/create\",\"params\":{\"token\":1}}");
        assertTrue(receive().get("result").isJsonNull());
        assertEquals(List.of("created 1"), notifications);
        send("{\"id\":7,\"method\":\"custom/unknown\"}");
        assertEquals(LspConnection.METHOD_NOT_FOUND,
            receive().getAsJsonObject("error").get("code").getAsInt());
        send("{\"method\":\"$/progress\",\"params\":{\"token\":1}}");
        FakeServer.await("the notification",
            () -> notifications.equals(List.of("created 1", "$/progress{\"token\":1}")));
    }

    @Test(timeout = TIMEOUT)
    public void cancelsOnTheServer() throws Exception
    {
        CompletableFuture<JsonElement> cancelled = connection.request("a", null, LONG);
        receive();
        cancelled.cancel(true);
        JsonObject message = receive();
        assertEquals("$/cancelRequest", message.get("method").getAsString());
        assertEquals(1, message.getAsJsonObject("params").get("id").getAsInt());

        CompletableFuture<JsonElement> late = connection.request("b", null, Duration.ofMillis(100));
        assertTrue(failure(late) instanceof TimeoutException);
        assertEquals("b", receive().get("method").getAsString());
        assertEquals("$/cancelRequest", receive().get("method").getAsString());
        send("{\"id\":2,\"result\":1}");

        CompletableFuture<JsonElement> next = connection.request("c", null, LONG);
        send("{\"id\":3,\"result\":3}");
        assertEquals(3, next.get().getAsInt());
        assertEquals("nothing was sent for the answered request", "c", receive().get("method").getAsString());
        assertEquals(0, fromClient.available());
    }

    @Test(timeout = TIMEOUT)
    public void skipsLogLinesBetweenMessages() throws Exception
    {
        CompletableFuture<JsonElement> answer = connection.request("a", null, LONG);
        write("10:15 INFO : started\r\n\r\nAnother line\n");
        send("{\"id\":1,\"result\":1}");
        assertEquals(1, answer.get().getAsInt());
        assertEquals("10:15 INFO : started\nAnother line\n", connection.noise());
    }

    @Test(timeout = TIMEOUT)
    public void endsOnMalformedMessage() throws Exception
    {
        CompletableFuture<JsonElement> pending = connection.request("a", null, LONG);
        send("{\"id\":");
        assertEquals(LspClosedException.Reason.PROTOCOL_ERROR, endAfter(pending));
        assertEquals(LspClosedException.Reason.PROTOCOL_ERROR, endAfter(connection.request("b", null, LONG)));
    }

    @Test(timeout = TIMEOUT)
    public void endsOnMessageThatIsNoObject() throws Exception
    {
        CompletableFuture<JsonElement> pending = connection.request("a", null, LONG);
        send("[1]");
        assertEquals(LspClosedException.Reason.PROTOCOL_ERROR, endAfter(pending));
    }

    @Test(timeout = TIMEOUT)
    public void endsOnOversizedMessage() throws Exception
    {
        CompletableFuture<JsonElement> pending = connection.request("a", null, LONG);
        write("Content-Length: " + (LIMIT + 1) + "\r\n\r\n");
        assertEquals(LspClosedException.Reason.PROTOCOL_ERROR, endAfter(pending));
    }

    @Test(timeout = TIMEOUT)
    public void endsOnEndlessNoise() throws Exception
    {
        CompletableFuture<JsonElement> pending = connection.request("a", null, LONG);
        write("x".repeat(100_000));
        assertEquals(LspClosedException.Reason.PROTOCOL_ERROR, endAfter(pending));
    }

    @Test(timeout = TIMEOUT)
    public void endsInsideMessage() throws Exception
    {
        CompletableFuture<JsonElement> pending = connection.request("a", null, LONG);
        write("Content-Length: 100\r\n\r\n{");
        toClient.close();
        assertEquals(LspClosedException.Reason.END_OF_STREAM, endAfter(pending));
    }
}
