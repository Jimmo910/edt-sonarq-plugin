/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net.child;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import ru.jimmo.edt.sonarq.core.net.Network;
import ru.jimmo.edt.sonarq.core.net.ProxyRoute;

/** Runs in a process of its own: asks a server through a proxy with a password, with both kinds of connections. */
public final class TunnelPasswordClient
{
    private TunnelPasswordClient()
    {
    }

    /** Prints the status of the one and the body of the other. */
    public static void main(String[] arguments) throws Exception
    {
        ProxyRoute route = new ProxyRoute(ProxyRoute.Type.HTTP, "127.0.0.1", Integer.parseInt(arguments[0]), "user",
            "password");
        Network network = new Network(_ -> route, () -> arguments[1]);
        try (HttpClient client = network.newHttpClient(Duration.ofSeconds(10), HttpClient.Redirect.NEVER);
            InputStream download = network.open(arguments[2]))
        {
            int status = client.send(HttpRequest.newBuilder(URI.create(arguments[2])).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
            System.out.println(status + " " + new String(download.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
