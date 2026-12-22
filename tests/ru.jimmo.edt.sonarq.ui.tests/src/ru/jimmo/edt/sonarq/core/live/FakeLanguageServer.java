/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A stand-in for the language server, run as a separate Java process by {@link FakeServer}.
 *
 * <p>It has to stay one class file without dependencies: only this file is copied to its class path. The first
 * argument is the behaviour at the start, the second the file to log to. Words in the analysed text choose the
 * answer: {@code MARK}, {@code LONG}, {@code MISSING} and {@code PARSE} are findings on their line,
 * {@code HANG}, {@code CRASH}, {@code BROKEN} and {@code ERROR} are failures. In the mode {@code late} the word
 * {@code LATE} makes the server begin to read the workspace, and the reports are empty until it has done so.
 */
public final class FakeLanguageServer
{
    static final int CRASH_EXIT = 7;

    private static final Pattern METHOD = Pattern.compile("\"method\":\"([^\"]*)\"");
    private static final Pattern ID = Pattern.compile("\"id\":(\"[^\"]*\"|\\d+)");
    private static final Pattern TEXT = Pattern.compile("\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"");

    private static final String[][] FINDINGS = { { "MARK", "MagicNumber" }, { "LONG", "LineLength" },
        { "MISSING", "MissingCommonModuleMethod" }, { "PARSE", "ParseError" } };

    private static PrintStream out;
    private static Path log;
    private static String mode;
    private static boolean populated;

    private FakeLanguageServer()
    {
    }

    public static void main(String[] args) throws Exception
    {
        mode = args[0];
        if ("sleep".equals(mode))
        {
            Thread.sleep(300_000L);
            return;
        }
        out = System.out;
        log = Path.of(args[1]);
        log("pid " + ProcessHandle.current().pid());
        log("args " + String.join(" ", args));
        log("options " + System.getenv("_JAVA_OPTIONS"));
        log("configuration " + System.getenv("APP_CONFIGURATION_PATH"));
        log("folder " + Path.of("").toAbsolutePath());
        if ("child".equals(mode) || "heir".equals(mode))
        {
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            ProcessBuilder builder = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                FakeLanguageServer.class.getName(), "sleep");
            if ("heir".equals(mode))
            {
                builder.inheritIO();
            }
            Process child = builder.start();
            log("pid " + child.pid());
        }
        if ("garbage".equals(mode))
        {
            for (int i = 0; i < 5000; i++)
            {
                out.println("this is not a protocol message " + i);
            }
            out.flush();
            Thread.sleep(300_000L);
        }
        if ("noise".equals(mode))
        {
            out.println("12:00 WARN : something was logged before the client was connected");
            out.println();
        }
        serve();
    }

    private static void serve() throws Exception
    {
        InputStream in = new BufferedInputStream(System.in);
        String text = "";
        while (true)
        {
            String message = read(in);
            if (message == null)
            {
                log("end of input");
                return;
            }
            String method = find(METHOD, message);
            String id = find(ID, message);
            log((method != null ? method : "answer " + message) + (id != null ? " #" + id : ""));
            if (method == null)
            {
                continue;
            }
            switch (method)
            {
            case "initialize":
                initialize(id);
                break;
            case "initialized":
                progress();
                break;
            case "textDocument/didOpen":
            case "textDocument/didChange":
                text = find(TEXT, message);
                log("text " + text);
                break;
            case "textDocument/diagnostic":
                diagnostic(id, text);
                break;
            case "shutdown":
                send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":null}");
                break;
            case "exit":
                System.exit(0);
                break;
            default:
                break;
            }
        }
    }

    private static void initialize(String id) throws Exception
    {
        switch (mode)
        {
        case "crash":
            System.err.println("cannot start");
            System.exit(CRASH_EXIT);
            break;
        case "memory":
            exhaustHeap();
            break;
        case "silent":
            return;
        case "refuse":
            send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"error\":{\"code\":-32603,\"message\":\"no\"}}");
            return;
        default:
            break;
        }
        send("{\"jsonrpc\":\"2.0\",\"id\":" + id
            + ",\"result\":{\"capabilities\":{},\"serverInfo\":{\"name\":\"fake\",\"version\":\"9.9\"}}}");
    }

    private static void exhaustHeap()
    {
        List<long[]> eaten = new ArrayList<>();
        while (true)
        {
            eaten.add(new long[1 << 17]);
        }
    }

    private static void progress() throws Exception
    {
        if ("noprogress".equals(mode) || "late".equals(mode) || "chatty".equals(mode))
        {
            return;
        }
        createProgress("a");
        if ("announced".equals(mode))
        {
            Thread.sleep(3000L);
        }
        sendProgress("a", "begin");
        sendProgress("a", "end");
        sendProgress("b", "begin");
        if ("endless".equals(mode))
        {
            return;
        }
        if ("slow".equals(mode))
        {
            Thread.sleep(1500L);
        }
        sendProgress("b", "report");
        log("populated");
        sendProgress("b", "end");
    }

    private static void createProgress(String token) throws IOException
    {
        send("{\"jsonrpc\":\"2.0\",\"id\":\"p1\",\"method\":\"window/workDoneProgress/create\","
            + "\"params\":{\"token\":\"" + token + "\"}}");
    }

    private static void sendProgress(String token, String kind) throws IOException
    {
        send("{\"jsonrpc\":\"2.0\",\"method\":\"$/progress\",\"params\":{\"token\":\"" + token
            + "\",\"value\":{\"kind\":\"" + kind + "\",\"message\":\"любой текст\"}}}");
    }

    private static void diagnostic(String id, String text) throws IOException
    {
        if ("chatty".equals(mode))
        {
            createProgress("c");
            sendProgress("c", "begin");
            sendProgress("c", "end");
        }
        if ("late".equals(mode) && !populated)
        {
            boolean load = text.contains("LATE");
            if (load)
            {
                createProgress("l");
                sendProgress("l", "begin");
            }
            send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":{\"kind\":\"full\",\"items\":[]}}");
            if (load)
            {
                sendProgress("l", "report");
                populated = true;
                log("populated");
                sendProgress("l", "end");
            }
            return;
        }
        if (text.contains("HANG"))
        {
            return;
        }
        if (text.contains("CRASH"))
        {
            System.exit(CRASH_EXIT);
        }
        if (text.contains("BROKEN"))
        {
            send("{\"jsonrpc\":");
            return;
        }
        if (text.contains("ERROR"))
        {
            send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"error\":{\"code\":-32801,\"message\":\"modified\"}}");
            return;
        }
        StringBuilder items = new StringBuilder();
        String[] lines = text.split("\\\\n", -1);
        for (int line = 0; line < lines.length; line++)
        {
            for (String[] finding : FINDINGS)
            {
                if (lines[line].contains(finding[0]))
                {
                    items.append(items.isEmpty() ? "" : ",").append("{\"range\":{\"start\":{\"line\":").append(line)
                        .append(",\"character\":1},\"end\":{\"line\":").append(line)
                        .append(",\"character\":5}},\"severity\":3,\"code\":\"").append(finding[1])
                        .append("\",\"message\":\"Сообщение\"}");
                }
            }
        }
        send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":{\"kind\":\"full\",\"items\":[" + items + "]}}");
    }

    private static String find(Pattern pattern, String message)
    {
        Matcher matcher = pattern.matcher(message);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String read(InputStream in) throws IOException
    {
        int length = -1;
        StringBuilder line = new StringBuilder();
        while (true)
        {
            int next = in.read();
            if (next < 0)
            {
                return null;
            }
            if (next != '\n')
            {
                line.append((char)next);
                continue;
            }
            String header = line.toString().strip();
            line.setLength(0);
            if (header.isEmpty())
            {
                return new String(in.readNBytes(length), StandardCharsets.UTF_8);
            }
            if (header.startsWith("Content-Length:"))
            {
                length = Integer.parseInt(header.substring("Content-Length:".length()).strip());
            }
        }
    }

    private static void send(String message) throws IOException
    {
        byte[] body = message.getBytes(StandardCharsets.UTF_8);
        out.write(("Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static void log(String line) throws IOException
    {
        Files.writeString(log, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE,
            StandardOpenOption.APPEND);
    }
}
