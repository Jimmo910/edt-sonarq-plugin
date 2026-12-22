/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A small HTTP proxy for tests, for plain requests and for tunnels. It knows no DNS: a host leads to the local port it
 * is told, so that servers may have any name.
 */
public final class TestProxy implements AutoCloseable
{
    private final ServerSocket socket;

    private final Map<String, Integer> hosts = new ConcurrentHashMap<>();

    private final Set<Socket> open = ConcurrentHashMap.newKeySet();

    private final List<String> requests = new CopyOnWriteArrayList<>();

    private volatile String expected;

    private volatile String challenge = "Basic realm=\"test\"";

    private volatile int refusal;

    /** Starts a proxy without a password on a free local port. */
    public TestProxy() throws IOException
    {
        socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(this::accept);
    }

    public int port()
    {
        return socket.getLocalPort();
    }

    /** The way through this proxy without a password. */
    public ProxyRoute route()
    {
        return route("", "");
    }

    /** The way through this proxy with a password. */
    public ProxyRoute route(String user, String password)
    {
        return new ProxyRoute(ProxyRoute.Type.HTTP, "127.0.0.1", port(), user, password);
    }

    /** Leads a host name to a local port. */
    public TestProxy host(String name, int port)
    {
        hosts.put(name, port);
        return this;
    }

    /** Wants a user name and a password. */
    public TestProxy protect(String user, String password)
    {
        expected = "Basic " + Base64.getEncoder()
            .encodeToString((user + ':' + password).getBytes(StandardCharsets.UTF_8));
        return this;
    }

    /** Offers this scheme when it wants a password. */
    public TestProxy challenge(String scheme)
    {
        challenge = scheme;
        return this;
    }

    /** Answers everything with a status. */
    public TestProxy refuse(int status)
    {
        refusal = status;
        return this;
    }

    /** The heads of the requests, as they were received. */
    public List<String> requests()
    {
        return requests;
    }

    private void accept()
    {
        while (!socket.isClosed())
        {
            try
            {
                Socket client = socket.accept();
                open.add(client);
                Thread.ofVirtual().start(() -> serve(client));
            }
            catch (IOException e)
            {
                return;
            }
        }
    }

    private void serve(Socket client)
    {
        try (client)
        {
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            String head = readHead(in);
            if (head.isEmpty())
            {
                return;
            }
            requests.add(head);
            String[] line = head.lines().findFirst().orElseThrow().split(" ");
            boolean tunnel = line[0].equals("CONNECT");
            if (refusal != 0)
            {
                answer(out, refusal + " Refused", "");
            }
            else if (expected != null && head.lines().noneMatch(("Proxy-Authorization: " + expected)::equalsIgnoreCase))
            {
                answer(out, "407 Proxy Authentication Required", "Proxy-Authenticate: " + challenge + "\r\n");
            }
            else
            {
                URI target = URI.create(tunnel ? "tunnel://" + line[1] : line[1]);
                try (Socket server = new Socket(InetAddress.getLoopbackAddress(),
                    hosts.getOrDefault(target.getHost(), target.getPort())))
                {
                    open.add(server);
                    if (tunnel)
                    {
                        out.write("HTTP/1.1 200 Connected\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    }
                    else
                    {
                        server.getOutputStream().write(forServer(head, line, target));
                    }
                    Thread.ofVirtual().start(() -> copy(in, server));
                    server.getInputStream().transferTo(out);
                }
            }
        }
        catch (IOException e)
        {
            // One of the sides has gone.
        }
        finally
        {
            open.remove(client);
        }
    }

    private static byte[] forServer(String head, String[] line, URI target)
    {
        StringBuilder text = new StringBuilder(line[0] + ' ' + target.getRawPath()
            + (target.getRawQuery() == null ? "" : '?' + target.getRawQuery()) + " HTTP/1.1\r\nConnection: close\r\n");
        head.lines().skip(1).filter(header -> !header.matches("(?i)(proxy-.*|connection|keep-alive):.*"))
            .filter(header -> !header.isEmpty()).forEach(header -> text.append(header).append("\r\n"));
        return text.append("\r\n").toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void answer(OutputStream out, String status, String headers) throws IOException
    {
        out.write(("HTTP/1.1 " + status + "\r\n" + headers + "Content-Length: 0\r\nConnection: close\r\n\r\n")
            .getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    private static void copy(InputStream in, Socket server)
    {
        try
        {
            in.transferTo(server.getOutputStream());
            server.shutdownOutput();
        }
        catch (IOException e)
        {
            // One of the sides has gone.
        }
    }

    private static String readHead(InputStream in) throws IOException
    {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        String text = "";
        while (!text.endsWith("\r\n\r\n"))
        {
            int next = in.read();
            if (next < 0)
            {
                return "";
            }
            head.write(next);
            text = next == '\n' ? head.toString(StandardCharsets.ISO_8859_1) : "";
        }
        return text;
    }

    @Override
    public void close() throws IOException
    {
        socket.close();
        for (Socket connection : open)
        {
            connection.close();
        }
    }
}
