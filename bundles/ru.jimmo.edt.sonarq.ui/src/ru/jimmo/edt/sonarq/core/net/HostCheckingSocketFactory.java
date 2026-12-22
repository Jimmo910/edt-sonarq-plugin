/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.net;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Makes sockets that check the host name themselves.
 *
 * <p>Without it {@code HttpsURLConnection} leaves the check to the host name verifier of the whole process when another
 * plug-in has replaced that one. A socket that has the check already is left as it is, and the verifier is not asked.
 */
final class HostCheckingSocketFactory extends SSLSocketFactory
{
    /** The rules for the name in a certificate, as Java calls them. */
    static final String HTTPS = "HTTPS"; //$NON-NLS-1$

    private final SSLSocketFactory factory;

    /**
     * @param factory makes the sockets, not {@code null}
     */
    HostCheckingSocketFactory(SSLSocketFactory factory)
    {
        this.factory = factory;
    }

    private static Socket checking(Socket socket)
    {
        SSLSocket tls = (SSLSocket)socket;
        SSLParameters parameters = tls.getSSLParameters();
        parameters.setEndpointIdentificationAlgorithm(HTTPS);
        tls.setSSLParameters(parameters);
        return tls;
    }

    @Override
    public String[] getDefaultCipherSuites()
    {
        return factory.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites()
    {
        return factory.getSupportedCipherSuites();
    }

    /** For a direct connection; without this method Java would connect in another way. */
    @Override
    public Socket createSocket() throws IOException
    {
        return checking(factory.createSocket());
    }

    /** For a connection through the tunnel of a proxy. */
    @Override
    public Socket createSocket(Socket socket, String host, int port, boolean autoClose) throws IOException
    {
        return checking(factory.createSocket(socket, host, port, autoClose));
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException
    {
        return checking(factory.createSocket(host, port));
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException
    {
        return checking(factory.createSocket(host, port, localHost, localPort));
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException
    {
        return checking(factory.createSocket(host, port));
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort)
        throws IOException
    {
        return checking(factory.createSocket(address, port, localAddress, localPort));
    }
}
