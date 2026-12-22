/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.analysis;

import java.io.IOException;
import java.io.InputStream;

import ru.jimmo.edt.sonarq.core.net.ConnectionException;
import ru.jimmo.edt.sonarq.core.net.Network;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;

/**
 * Opens an HTTP(S) download stream with bounded connect and read timeouts.
 *
 * <p>Used as the {@link DownloadFunction} for the managed analyzer downloads (the SonarScanner CLI and the
 * BSL Language Server distribution). Those who report a failed download show its message, so a problem with the proxy
 * or the certificate is explained in it in the language of the user.
 */
public final class TimeoutDownloads
{
    private TimeoutDownloads()
    {
    }

    /**
     * Opens a stream over the given URL, see {@link Network#open(String)}.
     *
     * @param url the download URL, not {@code null}
     * @return the response body stream, never {@code null}
     * @throws IOException if the connection cannot be opened or times out
     */
    public static InputStream open(String url) throws IOException
    {
        try
        {
            return Network.current().open(url);
        }
        catch (ConnectionException e)
        {
            throw ServerFailureMessages.inWords(e);
        }
    }
}
