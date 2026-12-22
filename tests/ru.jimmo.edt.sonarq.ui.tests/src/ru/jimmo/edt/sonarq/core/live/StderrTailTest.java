/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

/** Tests {@link StderrTail}. */
public class StderrTailTest
{
    private static StderrTail read(String text) throws InterruptedException
    {
        StderrTail tail = new StderrTail(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), "test");
        tail.await(20_000L);
        return tail;
    }

    @Test
    public void keepsWholeLines() throws Exception
    {
        String line = "-Dpassword=" + "x".repeat(88) + "\n";
        String text = read(line.repeat(1000) + "end").text();
        assertTrue(text.length() > 7000 && text.length() <= 8000);
        assertEquals(line.repeat(text.length() / 100) + "end", text);
    }

    @Test
    public void dropsLineThatIsTooLong() throws Exception
    {
        assertEquals("end", read("start\nsecret=" + "x".repeat(50_000) + "\nend").text());
        assertEquals("", read("x".repeat(50_000)).text());
    }

    @Test
    public void remembersExhaustedHeap() throws Exception
    {
        assertTrue(read(StderrTail.OUT_OF_MEMORY + "\n" + "x\n".repeat(20_000)).outOfMemory());
    }
}
