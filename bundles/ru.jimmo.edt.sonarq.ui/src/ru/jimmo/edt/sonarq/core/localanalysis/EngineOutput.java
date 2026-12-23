/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * Takes the progress out of the output of the engine and writes everything else to the log as it is. Works with bytes,
 * because a piece may end inside a line or a character.
 */
final class EngineOutput
{
    /** A longer line is not the progress and is not kept in memory. */
    private static final int MAX_LINE = 1024;

    private final OutputStream log;

    private final Consumer<EngineProgress> listener;

    /** The present line, or what is left of a long one, as long as it is not in the log. */
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();

    /** Whether the beginning of the present line is in the log already. */
    private boolean longLine;

    /** The last line with the progress, or {@code null}. */
    private String last;

    /**
     * @param log gets the output without the progress, not {@code null}
     * @param listener gets the progress, not {@code null}
     */
    EngineOutput(OutputStream log, Consumer<EngineProgress> listener)
    {
        this.log = log;
        this.listener = listener;
    }

    /**
     * @param piece the next piece of the output, not {@code null}
     * @param length the number of its bytes
     * @throws IOException if the log cannot be written
     */
    void write(byte[] piece, int length) throws IOException
    {
        for (int i = 0; i < length; i++)
        {
            byte next = piece[i];
            // The engine ends the progress with a carriage return only.
            boolean ends = next == '\r' || next == '\n';
            if (ends && takeProgress())
            {
                continue;
            }
            line.write(next);
            if (ends || line.size() >= MAX_LINE)
            {
                flushLine();
                longLine = !ends;
            }
        }
        log.flush();
    }

    /**
     * Writes what is left. The last progress goes to the log too: it tells how far a failed analysis came.
     *
     * @throws IOException if the log cannot be written
     */
    void end() throws IOException
    {
        if (!takeProgress())
        {
            flushLine();
        }
        if (last != null)
        {
            log.write(('\n' + last + '\n').getBytes(StandardCharsets.UTF_8));
        }
        log.flush();
    }

    private void flushLine() throws IOException
    {
        line.writeTo(log);
        line.reset();
    }

    private boolean takeProgress()
    {
        if (longLine || line.size() == 0)
        {
            return false;
        }
        String text = line.toString(StandardCharsets.UTF_8);
        EngineProgress progress = EngineProgress.parse(text);
        if (progress == null)
        {
            return false;
        }
        line.reset();
        last = text.strip();
        try
        {
            listener.accept(progress);
        }
        catch (RuntimeException e)
        {
            // The analysis does not depend on who watches it, and the output has to be read on.
        }
        return true;
    }
}
