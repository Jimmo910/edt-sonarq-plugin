/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/** Tests for {@link EngineOutput}. */
public class EngineOutputTest
{
    private static final String FIRST =
        "Analyzing files...   0% [                      ]    3/2184 (0:00:00 / 0:00:05) ";

    private static final String SECOND =
        "Analyzing files...  30% [======                ]  665/2184 (0:00:25 / 0:00:57) ";

    private static final String LAST =
        "Analyzing files... 100% [======================] 2184/2184 (0:01:47 / 0:00:00) ";

    private final ByteArrayOutputStream log = new ByteArrayOutputStream();

    private final List<Integer> seen = new ArrayList<>();

    private String logOf(String output, int pieceSize) throws IOException
    {
        log.reset();
        seen.clear();
        EngineOutput filter = new EngineOutput(log, progress -> seen.add(progress.done()));
        byte[] bytes = output.getBytes(StandardCharsets.UTF_8);
        for (int from = 0; from < bytes.length; from += pieceSize)
        {
            byte[] piece = Arrays.copyOfRange(bytes, from, Math.min(bytes.length, from + pieceSize));
            filter.write(piece, piece.length);
        }
        filter.end();
        return log.toString(StandardCharsets.UTF_8);
    }

    @Test
    public void onlyTheLastProgressGoesToTheLogHoweverTheOutputIsCut() throws IOException
    {
        String output = "Читаем метаданные\r\n\n" + FIRST + '\r' + SECOND + "\r2026 INFO Отчёт сохранён\n" + LAST
            + "\r\n\r" + LAST + "\r\n";
        for (int size = 1; size <= 200; size++)
        {
            assertEquals("Читаем метаданные\r\n\n2026 INFO Отчёт сохранён\n\n\r\n\n" + LAST.strip() + '\n',
                logOf(output, size));
            assertEquals(List.of(3, 665, 2184, 2184), seen);
        }
    }

    @Test
    public void anOutputWithoutProgressIsKeptAsItIs() throws IOException
    {
        String output = "one\r\n\r\ntwo\rthree\n" + "x".repeat(5000) + " │ конец\nfour";
        for (int size : new int[] { 1, 7, 1024, 8192 })
        {
            assertEquals(output, logOf(output, size));
            assertEquals(List.of(), seen);
        }
    }

    @Test
    public void anErrorBehindTheProgressStaysInTheLog() throws IOException
    {
        String error = "java.lang.OutOfMemoryError: Java heap space";
        assertTrue(logOf(FIRST + '\r' + SECOND + error, 10).contains(error));
        assertEquals(List.of(3), seen);
    }

    @Test
    public void aProgressWithoutItsEndIsReadWhenTheOutputEnds() throws IOException
    {
        assertEquals('\n' + SECOND.strip() + '\n', logOf(SECOND, 8));
        assertEquals(List.of(665), seen);
    }

    @Test
    public void aFailingListenerDoesNotStopTheReading() throws IOException
    {
        EngineOutput filter = new EngineOutput(log, _ ->
        {
            throw new IllegalStateException();
        });
        byte[] output = (SECOND + "\rnext\n").getBytes(StandardCharsets.UTF_8);
        filter.write(output, output.length);
        assertEquals("next\n", log.toString(StandardCharsets.UTF_8));
    }
}
