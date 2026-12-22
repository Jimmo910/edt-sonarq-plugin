/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * The client side of a JSON-RPC 2.0 conversation in the framing of the Language Server Protocol.
 *
 * <p>Two daemon threads belong to a connection: the reader dispatches incoming messages, the writer sends
 * queued ones. Callers never touch the streams, so a server that stops reading its input cannot block them.
 * Both threads end with the connection; the reader may stay in a blocking read until the other side closes the
 * stream, so the owner of a process has to end that process as well.
 *
 * <p>The server's log may reach its standard output before the client is connected. Lines outside a message
 * are therefore skipped, up to {@value #MAX_NOISE_BYTES} bytes between two messages. A malformed or oversized
 * message ends the connection; an answer that only lacks a proper result or error fails its request.
 */
final class LspConnection implements Closeable
{
    /** The largest message accepted by default: a report on a module of many thousands of issues fits. */
    static final int DEFAULT_MAX_MESSAGE_BYTES = 64 * 1024 * 1024;

    /** The JSON-RPC error code of a method the receiver does not implement. */
    static final int METHOD_NOT_FOUND = -32601;

    private static final int MAX_NOISE_BYTES = 64 * 1024;
    private static final int MAX_LINE_BYTES = 8 * 1024;
    private static final int KEPT_NOISE_CHARS = 2000;

    private static final String JSONRPC = "jsonrpc"; //$NON-NLS-1$
    private static final String JSONRPC_VERSION = "2.0"; //$NON-NLS-1$
    private static final String ID = "id"; //$NON-NLS-1$
    private static final String METHOD = "method"; //$NON-NLS-1$
    private static final String PARAMS = "params"; //$NON-NLS-1$
    private static final String RESULT = "result"; //$NON-NLS-1$
    private static final String ERROR = "error"; //$NON-NLS-1$
    private static final String CODE = "code"; //$NON-NLS-1$
    private static final String MESSAGE = "message"; //$NON-NLS-1$
    private static final String ITEMS = "items"; //$NON-NLS-1$
    private static final String CONTENT_LENGTH = "content-length"; //$NON-NLS-1$
    private static final String CONTENT_TYPE = "content-type"; //$NON-NLS-1$
    private static final String TOKEN = "token"; //$NON-NLS-1$
    private static final String CREATE_PROGRESS = "window/workDoneProgress/create"; //$NON-NLS-1$
    private static final String EMPTY = ""; //$NON-NLS-1$

    /** Requests of the server that need no action here and are answered with {@code null}. */
    private static final List<String> ACKNOWLEDGED_REQUESTS = List.of("client/registerCapability", //$NON-NLS-1$
        "client/unregisterCapability", CREATE_PROGRESS, //$NON-NLS-1$
        "window/showMessageRequest", "workspace/workspaceFolders", //$NON-NLS-1$ //$NON-NLS-2$
        "workspace/diagnostic/refresh"); //$NON-NLS-1$

    /** Ends the writer thread. */
    private static final byte[] END_OF_QUEUE = new byte[0];

    private final Gson gson = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
    private final InputStream in;
    private final OutputStream out;
    private final LspListener listener;
    private final int maxMessageBytes;
    private final Thread reader;
    private final Thread writer;
    private final BlockingQueue<byte[]> outgoing = new LinkedBlockingQueue<>();
    private final Map<Integer, CompletableFuture<JsonElement>> pending = new ConcurrentHashMap<>();
    private final AtomicInteger lastId = new AtomicInteger();
    private final Object closeLock = new Object();
    private final StringBuffer noise = new StringBuffer();
    private volatile LspClosedException closed;

    /**
     * Creates a connection; {@link #start()} begins the conversation.
     *
     * @param in what the server sends, not {@code null}
     * @param out what the server reads, not {@code null}
     * @param listener receives notifications and the end of the connection, not {@code null}
     * @param maxMessageBytes the size limit of one incoming message
     * @param name the suffix of the thread names, not {@code null}
     */
    LspConnection(InputStream in, OutputStream out, LspListener listener, int maxMessageBytes, String name)
    {
        this.in = new BufferedInputStream(in);
        this.out = out;
        this.listener = listener;
        this.maxMessageBytes = maxMessageBytes;
        this.reader = daemon(this::readLoop, "sonarq-lsp-reader-" + name); //$NON-NLS-1$
        this.writer = daemon(this::writeLoop, "sonarq-lsp-writer-" + name); //$NON-NLS-1$
    }

    private static Thread daemon(Runnable body, String name)
    {
        Thread thread = new Thread(body, name);
        thread.setDaemon(true);
        return thread;
    }

    /** Starts the reader and the writer. */
    void start()
    {
        reader.start();
        writer.start();
    }

    /**
     * Sends a request.
     *
     * <p>When the returned future is cancelled or runs into the deadline, the server is told by
     * {@code $/cancelRequest} and a late answer is ignored.
     *
     * @param method the method name, not {@code null}
     * @param params the parameters, or {@code null} for none
     * @param deadline how long to wait for the answer, not {@code null}
     * @return the {@code result} member; fails with {@link LspResponseException}, {@link LspClosedException} or
     *     {@link java.util.concurrent.TimeoutException}
     */
    CompletableFuture<JsonElement> request(String method, JsonObject params, Duration deadline)
    {
        Integer id = Integer.valueOf(lastId.incrementAndGet());
        CompletableFuture<JsonElement> answer = new CompletableFuture<>();
        pending.put(id, answer);
        answer.whenComplete((result, failure) -> withdraw(id));
        JsonObject message = message(method, params);
        message.addProperty(ID, id);
        send(message);
        LspClosedException end = closed;
        if (end != null)
        {
            // The connection may have ended after its pending requests were failed and before this one was added.
            pending.remove(id);
            answer.completeExceptionally(end);
        }
        return answer.orTimeout(deadline.toNanos(), TimeUnit.NANOSECONDS);
    }

    /**
     * Tells the server that nobody waits for a request any more. Answered requests are no longer pending by the
     * time their future completes, so nothing is sent for them.
     *
     * @param id the request id, not {@code null}
     */
    private void withdraw(Integer id)
    {
        if (pending.remove(id) != null)
        {
            JsonObject params = new JsonObject();
            params.addProperty(ID, id);
            sendNotification("$/cancelRequest", params); //$NON-NLS-1$
        }
    }

    /**
     * Sends a notification.
     *
     * @param method the method name, not {@code null}
     * @param params the parameters, or {@code null} for none
     */
    void sendNotification(String method, JsonObject params)
    {
        send(message(method, params));
    }

    private static JsonObject message(String method, JsonObject params)
    {
        JsonObject message = new JsonObject();
        message.addProperty(JSONRPC, JSONRPC_VERSION);
        message.addProperty(METHOD, method);
        if (params != null)
        {
            message.add(PARAMS, params);
        }
        return message;
    }

    private void send(JsonObject message)
    {
        if (closed == null)
        {
            outgoing.add(gson.toJson(message).getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Why the connection ended.
     *
     * @return the reason, or {@code null} while the connection is open
     */
    LspClosedException closed()
    {
        return closed;
    }

    /**
     * The last text the server printed outside the protocol.
     *
     * @return the text, never {@code null}
     */
    String noise()
    {
        return noise.toString();
    }

    /** Ends the connection and fails the requests that wait for an answer. Repeated calls do nothing. */
    @Override
    public void close()
    {
        end(LspClosedException.Reason.CLOSED, "closed by the client"); //$NON-NLS-1$
    }

    /**
     * Waits for both threads to end.
     *
     * @param millis the longest wait for each of them
     * @return {@code true} when both have ended
     * @throws InterruptedException if the calling thread is interrupted
     */
    boolean awaitThreads(long millis) throws InterruptedException
    {
        reader.join(millis);
        writer.join(millis);
        return !reader.isAlive() && !writer.isAlive();
    }

    private void end(LspClosedException.Reason reason, String message)
    {
        LspClosedException end = new LspClosedException(reason, message);
        synchronized (closeLock)
        {
            if (closed != null)
            {
                return;
            }
            closed = end;
        }
        outgoing.clear();
        outgoing.add(END_OF_QUEUE);
        for (Integer id : List.copyOf(pending.keySet()))
        {
            CompletableFuture<JsonElement> answer = pending.remove(id);
            if (answer != null)
            {
                answer.completeExceptionally(end);
            }
        }
        listener.connectionClosed();
    }

    private void writeLoop()
    {
        try (OutputStream stream = out)
        {
            byte[] body = outgoing.take();
            while (body != END_OF_QUEUE)
            {
                String header = "Content-Length: " + body.length + "\r\n\r\n"; //$NON-NLS-1$ //$NON-NLS-2$
                stream.write(header.getBytes(StandardCharsets.US_ASCII));
                stream.write(body);
                if (outgoing.isEmpty())
                {
                    stream.flush();
                }
                body = outgoing.take();
            }
        }
        catch (IOException e)
        {
            end(LspClosedException.Reason.END_OF_STREAM, String.valueOf(e.getMessage()));
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            close();
        }
    }

    private void readLoop()
    {
        try (InputStream stream = in)
        {
            while (closed == null)
            {
                int length = readHeader(stream);
                byte[] body = stream.readNBytes(length);
                if (body.length < length)
                {
                    end(LspClosedException.Reason.END_OF_STREAM, "the output ended inside a message"); //$NON-NLS-1$
                    return;
                }
                dispatch(JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject());
            }
        }
        catch (LspClosedException e)
        {
            end(e.reason(), e.getMessage());
        }
        catch (IOException e)
        {
            end(LspClosedException.Reason.END_OF_STREAM, String.valueOf(e.getMessage()));
        }
        catch (RuntimeException e)
        {
            // Gson reports a broken document, or a member of an unexpected type, as various unchecked exceptions.
            end(LspClosedException.Reason.PROTOCOL_ERROR, String.valueOf(e.getMessage()));
        }
    }

    /**
     * Reads up to the end of the next message header, skipping text that is not a header.
     *
     * @param stream the server output, not {@code null}
     * @return the length of the message body, in bytes
     * @throws IOException if the output ends or is not the protocol
     */
    private int readHeader(InputStream stream) throws IOException
    {
        int length = -1;
        int skipped = 0;
        while (true)
        {
            String line = readLine(stream);
            int colon = line.indexOf(':');
            String name = colon > 0 ? line.substring(0, colon).strip() : EMPTY;
            if (CONTENT_LENGTH.equalsIgnoreCase(name))
            {
                length = parseLength(line.substring(colon + 1).strip());
            }
            else if (line.isEmpty() && length >= 0)
            {
                return length;
            }
            else if (!CONTENT_TYPE.equalsIgnoreCase(name))
            {
                skipped += line.length() + 1;
                keepNoise(line);
                if (skipped > MAX_NOISE_BYTES)
                {
                    throw new LspClosedException(LspClosedException.Reason.PROTOCOL_ERROR,
                        "the output is not the protocol"); //$NON-NLS-1$
                }
            }
        }
    }

    private int parseLength(String value) throws LspClosedException
    {
        try
        {
            int length = Integer.parseInt(value);
            if (length >= 0 && length <= maxMessageBytes)
            {
                return length;
            }
        }
        catch (NumberFormatException e)
        {
            // Falls through to the same failure as a length out of range.
        }
        throw new LspClosedException(LspClosedException.Reason.PROTOCOL_ERROR,
            "unacceptable message length: " + value); //$NON-NLS-1$
    }

    private void keepNoise(String line)
    {
        if (!line.isEmpty())
        {
            synchronized (noise)
            {
                noise.append(line).append('\n');
                if (noise.length() > KEPT_NOISE_CHARS)
                {
                    // Whole lines only: the rest of a cut one could not be recognised as a secret.
                    noise.delete(0, noise.indexOf("\n", noise.length() - KEPT_NOISE_CHARS - 1) + 1); //$NON-NLS-1$
                }
            }
        }
    }

    /**
     * Reads one line without its terminator; a line over {@value #MAX_LINE_BYTES} bytes is returned in pieces.
     *
     * @param stream the server output, not {@code null}
     * @return the line, never {@code null}
     * @throws IOException if the output ends
     */
    private static String readLine(InputStream stream) throws IOException
    {
        byte[] line = new byte[MAX_LINE_BYTES];
        int length = 0;
        while (length < MAX_LINE_BYTES)
        {
            int next = stream.read();
            if (next < 0)
            {
                throw new LspClosedException(LspClosedException.Reason.END_OF_STREAM,
                    "the output ended"); //$NON-NLS-1$
            }
            if (next == '\n')
            {
                break;
            }
            line[length++] = (byte)next;
        }
        if (length > 0 && line[length - 1] == '\r')
        {
            length--;
        }
        return new String(line, 0, length, StandardCharsets.UTF_8);
    }

    private void dispatch(JsonObject message) throws LspClosedException
    {
        JsonElement id = message.get(ID);
        boolean hasId = id != null && !id.isJsonNull();
        if (message.has(METHOD))
        {
            String method = message.get(METHOD).getAsString();
            JsonElement params = message.get(PARAMS);
            JsonObject object = params != null && params.isJsonObject() ? params.getAsJsonObject() : new JsonObject();
            if (hasId)
            {
                answer(id, method, object);
            }
            else
            {
                listener.notificationReceived(method, object);
            }
        }
        else
        {
            Integer request = requestId(id);
            CompletableFuture<JsonElement> answer = pending.get(request);
            if (answer != null)
            {
                complete(request, answer, message);
            }
        }
    }

    /**
     * Reads the id of an answer. Without a usable one nobody can tell which request the server has finished.
     *
     * @param id the {@code id} member, may be {@code null}
     * @return the id, never {@code null}
     * @throws LspClosedException if it is not an integer this side could have sent
     */
    private static Integer requestId(JsonElement id) throws LspClosedException
    {
        try
        {
            if (id instanceof JsonPrimitive number && number.isNumber())
            {
                return Integer.valueOf(exactInt(number));
            }
        }
        catch (ArithmeticException | NumberFormatException e)
        {
            // Falls through to the same failure as an id of another type.
        }
        throw new LspClosedException(LspClosedException.Reason.PROTOCOL_ERROR,
            "an answer without a usable id"); //$NON-NLS-1$
    }

    /**
     * Reads an integer without the silent truncation of {@link JsonElement#getAsInt()}.
     *
     * @param number the number, not {@code null}
     * @return the value
     */
    private static int exactInt(JsonPrimitive number)
    {
        return new BigDecimal(number.getAsString()).intValueExact();
    }

    private void complete(Integer id, CompletableFuture<JsonElement> answer, JsonObject message)
    {
        JsonElement error = message.get(ERROR);
        JsonElement result = message.get(RESULT);
        LspResponseException failure = null;
        if (error != null && !error.isJsonNull())
        {
            failure = failure(error);
        }
        else if (result == null)
        {
            failure = malformed("neither a result nor an error"); //$NON-NLS-1$
        }
        // Not pending any more by the time it completes, see withdraw().
        pending.remove(id);
        if (failure != null)
        {
            answer.completeExceptionally(failure);
        }
        else
        {
            answer.complete(result);
        }
    }

    private static LspResponseException failure(JsonElement error)
    {
        try
        {
            if (error instanceof JsonObject object && object.get(CODE) instanceof JsonPrimitive code)
            {
                JsonElement text = object.get(MESSAGE);
                return new LspResponseException(exactInt(code),
                    text != null && text.isJsonPrimitive() ? text.getAsString() : EMPTY);
            }
        }
        catch (ArithmeticException | NumberFormatException e)
        {
            // Falls through to the same failure as an absent code.
        }
        return malformed("an error without a proper code"); //$NON-NLS-1$
    }

    private static LspResponseException malformed(String what)
    {
        return new LspResponseException(0, "Malformed answer: " + what); //$NON-NLS-1$
    }

    /**
     * Answers a request of the server.
     *
     * @param id the request id, a number or a string, returned as received
     * @param method the method name, not {@code null}
     * @param params the parameters, not {@code null}
     */
    private void answer(JsonElement id, String method, JsonObject params)
    {
        JsonObject reply = new JsonObject();
        reply.addProperty(JSONRPC, JSONRPC_VERSION);
        reply.add(ID, id);
        if ("workspace/configuration".equals(method)) //$NON-NLS-1$
        {
            // One value is due for every requested section; null means that the client has no setting for it.
            JsonArray values = new JsonArray();
            JsonElement items = params.get(ITEMS);
            int count = items != null && items.isJsonArray() ? items.getAsJsonArray().size() : 0;
            for (int i = 0; i < count; i++)
            {
                values.add(JsonNull.INSTANCE);
            }
            reply.add(RESULT, values);
        }
        else if (ACKNOWLEDGED_REQUESTS.contains(method))
        {
            JsonElement token = params.get(TOKEN);
            if (CREATE_PROGRESS.equals(method) && token != null)
            {
                listener.progressCreated(token);
            }
            reply.add(RESULT, JsonNull.INSTANCE);
        }
        else
        {
            JsonObject error = new JsonObject();
            error.addProperty(CODE, Integer.valueOf(METHOD_NOT_FOUND));
            error.addProperty(MESSAGE, "Unsupported method: " + method); //$NON-NLS-1$
            reply.add(ERROR, error);
        }
        send(reply);
    }
}
