/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Drains the standard error of the server on a daemon thread, so that a full pipe never blocks it. */
final class StderrTail
{
    /**
     * What a Java process prints when its heap is exhausted. The package belongs to it: the short name also
     * occurs in the echo of the options every start prints.
     */
    static final String OUT_OF_MEMORY = "java.lang.OutOfMemoryError"; //$NON-NLS-1$

    private static final int CHUNK_BYTES = 8192;
    private static final int KEPT_CHARS = 8000;

    private final StringBuilder tail = new StringBuilder();
    private final Thread thread;
    private boolean outOfMemory;

    /** Set while the rest of a line is skipped whose beginning is not kept. */
    private boolean skipping;

    /**
     * Starts draining a stream.
     *
     * @param stream the standard error of the process, not {@code null}
     * @param name the suffix of the thread name, not {@code null}
     */
    StderrTail(InputStream stream, String name)
    {
        thread = new Thread(() -> drain(stream), "sonarq-lsp-stderr-" + name); //$NON-NLS-1$
        thread.setDaemon(true);
        thread.start();
    }

    private void drain(InputStream stream)
    {
        try (InputStream source = stream)
        {
            byte[] buffer = new byte[CHUNK_BYTES];
            int read = source.read(buffer);
            while (read >= 0)
            {
                append(new String(buffer, 0, read, StandardCharsets.UTF_8));
                read = source.read(buffer);
            }
        }
        catch (IOException e)
        {
            // The stream closes together with the process.
        }
    }

    private synchronized void append(String text)
    {
        int from = Math.max(0, tail.length() - OUT_OF_MEMORY.length());
        tail.append(text);
        outOfMemory |= tail.indexOf(OUT_OF_MEMORY, from) >= 0;
        // Whole lines only: the rest of a cut one could not be recognised as a secret.
        int cut = skipping ? 1 : tail.length() - KEPT_CHARS;
        if (cut > 0)
        {
            int end = tail.indexOf("\n", cut - 1); //$NON-NLS-1$
            skipping = end < 0;
            tail.delete(0, skipping ? tail.length() : end + 1);
        }
    }

    /**
     * Tells whether the process has reported an exhausted heap at any time.
     *
     * @return {@code true} if it has
     */
    synchronized boolean outOfMemory()
    {
        return outOfMemory;
    }

    /**
     * The last text of the stream.
     *
     * @return the text, never {@code null}
     */
    synchronized String text()
    {
        return tail.toString();
    }

    /**
     * Waits for the end of the stream.
     *
     * @param millis the longest wait
     * @throws InterruptedException if the calling thread is interrupted
     */
    void await(long millis) throws InterruptedException
    {
        thread.join(millis);
    }
}
